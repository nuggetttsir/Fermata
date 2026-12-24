package me.aap.fermata.ai;

import android.content.Context;

import static java.nio.charset.StandardCharsets.UTF_8;
import static me.aap.utils.async.Completed.completedVoid;
import static me.aap.utils.async.Completed.failed;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import androidx.annotation.NonNull;

import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.async.Promise;
import me.aap.utils.function.BooleanSupplier;
import me.aap.utils.function.IntSupplier;
import me.aap.utils.function.Supplier;
import me.aap.utils.io.IoUtils;
import me.aap.utils.log.Log;
import me.aap.utils.net.http.HttpConnection;
import me.aap.utils.net.http.HttpHeader;
import me.aap.utils.net.http.HttpMethod;
import me.aap.utils.net.http.HttpStatusCode;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;

/**
 * Cloud AI provider speaking the OpenAI chat-completions protocol (works with OpenAI and any
 * compatible service - Ollama, LM Studio, OpenRouter, llama.cpp server...). The endpoint, the
 * model and the key are user preferences; nothing is hardcoded.
 * <p>
 * The model is asked to answer with strict JSON {@code {"intent": "...", "slots": {...},
 * "reply": "..."}} limited to the whitelist intents; anything else falls back to CHAT.
 *
 * @author Fermata AI assistant
 */
public class OpenAiCompatProvider implements AiProvider, AssistantPrefs {

	/** Supply of the provider configuration and the network state - keeps the class testable. */
	public interface Config {
		boolean getBooleanPref(Pref<BooleanSupplier> pref);

		String getStringPref(Pref<Supplier<String>> pref);

		int getIntPref(Pref<IntSupplier> pref);

		boolean isOnline();

		/** Performs the HTTP POST. Returns the response body, or fails the future. */
		FutureSupplier<String> postJson(@NonNull String url, @NonNull String json, int timeoutSec);
	}

	static final String SYSTEM_PROMPT =
			"You are the voice assistant of the Fermata media player (music, video, IPTV). " +
					"Understand the user's utterance and reply with STRICT JSON only, no markdown: " +
					"{\"intent\": one of [PLAY,PAUSE,RESUME,STOP,NEXT,PREVIOUS,SEEK,SEEK_TO,SPEED,SEARCH," +
					"OPEN_SECTION,RESUME_LAST,VOLUME,EQUALIZER,FAVORITES,IPTV_PROGRAMS,RECOMMEND,HISTORY," +
					"MEMORY_MANAGE,APP_INFO,CONFIRM,DENY,HELP,CHAT,UNKNOWN], \"slots\": {\"query\": \"...\"," +
					"\"kind\": \"...\", \"section\": \"...\", \"seconds\": \"...\", \"speed\": \"...\"," +
					"\"volume\": \"...\", \"ordinal\": \"...\", \"subject\": \"...\", \"fav_action\": \"...\"," +
					"\"eq_target\": \"...\", \"eq_delta\": \"...\", \"memory_action\": \"...\"}, " +
					"\"reply\": \"short friendly spoken answer\"}. " +
					"Use UNKNOWN if the utterance is not about media control. Never invent media titles.";

	private final Config cfg;

	public OpenAiCompatProvider(@NonNull Config cfg) {
		this.cfg = cfg;
	}

	@Override
	@NonNull
	public String getName() {
		return "Cloud (" + cfg.getStringPref(CLOUD_MODEL) + ")";
	}

	@Override
	public boolean isAvailable() {
		return cfg.getBooleanPref(CLOUD_ENABLED) && !cfg.getStringPref(CLOUD_KEY).isBlank() && cfg.isOnline();
	}

	@Override
	public FutureSupplier<NluResult> understand(@NonNull String utterance,
																								@NonNull List<ConversationManager.Turn> history) {
		if (!isAvailable()) return failed(new IllegalStateException("Cloud provider is not configured"));
		String key = cfg.getStringPref(CLOUD_KEY).trim();
		String model = cfg.getStringPref(CLOUD_MODEL).trim();
		int timeout = Math.max(2, cfg.getIntPref(CLOUD_TIMEOUT));

		try {
			JSONArray msgs = new JSONArray();
			msgs.put(msg("system", SYSTEM_PROMPT));
			int from = Math.max(0, history.size() - 8);
			for (int i = from; i < history.size(); i++) {
				ConversationManager.Turn t = history.get(i);
				msgs.put(msg(t.user ? "user" : "assistant", t.text));
			}
			msgs.put(msg("user", utterance));

			JSONObject body = new JSONObject();
			body.put("model", model);
			body.put("temperature", 0.2);
			body.put("max_tokens", 300);
			body.put("messages", msgs);

			String json = body.toString();
			return cfg.postJson(cfg.getStringPref(CLOUD_URL), json, timeout).map(resp -> parse(utterance, resp));
		} catch (Exception e) {
			return failed(e);
		}
	}

	private static JSONObject msg(String role, String content) throws org.json.JSONException {
		JSONObject o = new JSONObject();
		o.put("role", role);
		o.put("content", content);
		return o;
	}

	@NonNull
	NluResult parse(@NonNull String utterance, @NonNull String response) {
		String content;
		try {
			JSONObject root = new JSONObject(response);
			JSONArray choices = root.getJSONArray("choices");
			content = choices.getJSONObject(0).getJSONObject("message").getString("content");
		} catch (Exception e) {
			throw new IllegalArgumentException("Malformed provider response", e);
		}
		// Strip possible markdown fences
		content = content.trim();
		if (content.startsWith("```")) {
			content = content.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("```\\s*$", "").trim();
		}
		int start = content.indexOf('{');
		int end = content.lastIndexOf('}');
		if ((start < 0) || (end <= start)) throw new IllegalArgumentException("No JSON in provider reply");

		JSONObject o;
		try {
			o = new JSONObject(content.substring(start, end + 1));
		} catch (Exception e) {
			throw new IllegalArgumentException("Bad JSON in provider reply", e);
		}

		String intentName = o.optString("intent", "UNKNOWN");
		NluResult.Intent intent;
		try {
			intent = NluResult.Intent.valueOf(intentName.toUpperCase(java.util.Locale.ROOT));
		} catch (IllegalArgumentException e) {
			intent = NluResult.Intent.UNKNOWN;
		}

		Map<String, String> slots = new HashMap<>();
		JSONObject js = o.optJSONObject("slots");
		if (js != null) {
			var keys = js.keys();
			while (keys.hasNext()) {
				String k = keys.next();
				String v = String.valueOf(js.opt(k));
				if (!v.isBlank() && !"null".equals(v)) slots.put(k, v);
			}
		}
		String reply = o.optString("reply", "");
		if (!reply.isBlank()) slots.put(NluResult.SLOT_REPLY, reply);
		return new NluResult(intent, slots, 0.8f, utterance, false);
	}

	@Override
	public FutureSupplier<String> chat(@NonNull String utterance,
																		 @NonNull List<ConversationManager.Turn> history) {
		if (!isAvailable()) return failed(new IllegalStateException("Cloud provider is not configured"));
		String key = cfg.getStringPref(CLOUD_KEY).trim();
		String model = cfg.getStringPref(CLOUD_MODEL).trim();
		int timeout = Math.max(2, cfg.getIntPref(CLOUD_TIMEOUT));
		try {
			JSONArray msgs = new JSONArray();
			msgs.put(msg("system", "You are the in-car assistant of the Fermata media player. " +
					"Answer briefly (max 2 sentences), conversationally, without markdown. " +
					"You cannot play anything - for playback requests tell the user to ask for media."));
			int from = Math.max(0, history.size() - 8);
			for (int i = from; i < history.size(); i++) {
				ConversationManager.Turn t = history.get(i);
				msgs.put(msg(t.user ? "user" : "assistant", t.text));
			}
			msgs.put(msg("user", utterance));
			JSONObject body = new JSONObject();
			body.put("model", model);
			body.put("temperature", 0.5);
			body.put("max_tokens", 150);
			body.put("messages", msgs);
			return cfg.postJson(cfg.getStringPref(CLOUD_URL), body.toString(), timeout)
					.map(resp -> {
						JSONObject root = new JSONObject(resp);
						return root.getJSONArray("choices").getJSONObject(0)
								.getJSONObject("message").getString("content").trim();
					});
		} catch (Exception e) {
			return failed(e);
		}
	}

	/** The real network {@link Config} backed by the application preference store. */
	public static class NetworkConfig implements Config, AssistantPrefs {
		private final PreferenceStore store;

		public NetworkConfig(PreferenceStore store) {
			this.store = store;
		}

		@Override
		public boolean getBooleanPref(Pref<BooleanSupplier> pref) {
			return store.getBooleanPref(pref);
		}

		@Override
		public String getStringPref(Pref<Supplier<String>> pref) {
			return store.getStringPref(pref);
		}

		@Override
		public int getIntPref(Pref<IntSupplier> pref) {
			return store.getIntPref(pref);
		}

		@Override
		public boolean isOnline() {
			Context ctx = me.aap.fermata.FermataApplication.get();
			android.net.ConnectivityManager cm =
					(android.net.ConnectivityManager) ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
			if (cm == null) return false;
			android.net.NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
			return (caps != null) && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
		}

		@Override
		@NonNull
		public FutureSupplier<String> postJson(@NonNull String url, @NonNull String json, int timeoutSec) {
			Promise<String> p = new Promise<>();
			HttpConnection.connect(o -> {
				o.url(url);
				o.method = HttpMethod.POST;
				o.responseTimeout = (int) TimeUnit.SECONDS.toMillis(timeoutSec);
				o.builder = b -> {
					b.addHeader(HttpHeader.ACCEPT);
					b.addHeader(HttpHeader.CONTENT_TYPE, "application/json");
					b.addHeader(HttpHeader.AUTHORIZATION, "Bearer " + store.getStringPref(CLOUD_KEY).trim());
					return b.build(java.nio.ByteBuffer.wrap(json.getBytes(UTF_8)));
				};
			}, (resp, err) -> {
				if (err != null) {
					p.completeExceptionally(err);
					return failed(err);
				}
				if (resp.getStatusCode() != HttpStatusCode.OK) {
					err = new java.io.IOException("Provider request failed: HTTP " +
							resp.getStatusCode() + " " + resp.getReason());
					p.completeExceptionally(err);
					return failed(err);
				}
				return resp.getPayload((bb, perr) -> {
					if (perr != null) {
						p.completeExceptionally(perr);
						return failed(perr);
					}
					try {
						bb = IoUtils.getFrom(bb);
						p.complete(new String(bb.array(), bb.arrayOffset(), bb.remaining(), UTF_8));
					} catch (Exception e) {
						p.completeExceptionally(e);
						return failed(e);
					}
					return completedVoid();
				});
			});

			return p.main();
		}
	}
}
