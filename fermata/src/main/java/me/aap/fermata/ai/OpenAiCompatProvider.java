package me.aap.fermata.ai;

import android.content.Context;

import static java.nio.charset.StandardCharsets.UTF_8;
import static me.aap.utils.async.Completed.completedVoid;
import static me.aap.utils.async.Completed.failed;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;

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
	private static final int MAX_STEPS = 6;
	private static final String MAX_STEPS_TEXT = "6";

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
			"You are the voice assistant of the Fermata media player (music, video, IPTV, YouTube, " +
					"web browser). Understand what the user means, in any wording, and reply with STRICT " +
					"JSON only, no markdown: {\"actions\": [{\"name\": \"...\", \"value\": \"...\"}], " +
					"\"reply\": \"short friendly spoken answer\"}. " +
					"List every action that the user asked for, in the order to run them (at most " +
					MAX_STEPS_TEXT + "). Use only the names listed below; value is empty if the action " +
					"needs none. The actions play and recommend also take \"kind\": music or video, " +
					"set_setting and reset_setting take car or phone. " +
					"For general questions and conversation leave actions empty and answer in reply " +
					"(max 2 sentences). If you cannot tell what the user means, leave both empty. " +
					"Never invent media titles. Actions about a page need YouTube or the browser: if " +
					"neither is shown, use open_section first. ACTIONS:" + AiActions.describe();

	private static final String GEMINI_URL =
			"https://generativelanguage.googleapis.com/v1beta/openai/chat/completions";
	private static final String GEMINI_MODEL = "gemini-3.5-flash-lite";
	/** Thinking models spend part of this budget before writing any answer. */
	private static final int MAX_TOKENS = 2048;

	private final Config cfg;
	private volatile String screen = "";

	/** What is shown now, so that the AI can choose between the page and the library. */
	void setScreen(@NonNull String screen) {
		this.screen = screen;
	}

	public OpenAiCompatProvider(@NonNull Config cfg) {
		this.cfg = cfg;
	}

	@Override
	@NonNull
	public String getName() {
		String url = endpoint(cfg.getStringPref(CLOUD_URL));
		return "Cloud (" + model(url, cfg.getStringPref(CLOUD_MODEL)) + ")";
	}

	@Override
	public long timeoutMillis() {
		// One second more than the HTTP timeout, so that the HTTP error is reported first
		return (Math.max(2, cfg.getIntPref(CLOUD_TIMEOUT)) + 1) * 1000L;
	}

	/** Completes a server or base address to the full chat-completions endpoint. */
	@NonNull
	static String endpoint(@NonNull String url) {
		String u = url.trim();
		while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
		if (u.isEmpty()) return u;
		if (!u.contains("://")) u = "https://" + u;
		// Google has a single OpenAI-compatible endpoint, whatever path was typed
		if (u.matches("(?i)https?://generativelanguage\\.googleapis\\.com(:443)?(/.*)?")) {
			return GEMINI_URL;
		}
		if (u.endsWith("/chat/completions")) return u;
		if (u.endsWith("/v1") || u.endsWith("/openai")) return u + "/chat/completions";
		boolean hostOnly = u.indexOf('/', u.indexOf("://") + 3) < 0;
		return hostOnly ? u + "/v1/chat/completions" : u;
	}

	/** For Google: replaces values that can't be a Gemini model, such as "v1beta". */
	@NonNull
	static String model(@NonNull String endpoint, @NonNull String model) {
		String m = model.trim();
		if (!GEMINI_URL.equals(endpoint)) return m;
		if (m.startsWith("models/")) m = m.substring("models/".length());
		boolean invalid = m.isEmpty() || m.matches("v[0-9]+(alpha|beta)?") || m.startsWith("gpt-");
		return invalid ? GEMINI_MODEL : m;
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
		String url = endpoint(cfg.getStringPref(CLOUD_URL));
		String model = model(url, cfg.getStringPref(CLOUD_MODEL));
		int timeout = Math.max(2, cfg.getIntPref(CLOUD_TIMEOUT));

		try {
			JSONArray msgs = new JSONArray();
			msgs.put(msg("system", screen.isEmpty() ? SYSTEM_PROMPT :
					SYSTEM_PROMPT + "\nShown now: " + screen + "."));
			int from = Math.max(0, history.size() - 8);
			for (int i = from; i < history.size(); i++) {
				ConversationManager.Turn t = history.get(i);
				msgs.put(msg(t.user ? "user" : "assistant", t.text));
			}
			msgs.put(msg("user", utterance));

			JSONObject body = new JSONObject();
			body.put("model", model);
			body.put("temperature", 0.2);
			body.put("max_tokens", MAX_TOKENS);
			body.put("messages", msgs);

			String json = body.toString();
			return cfg.postJson(url, json, timeout).map(resp -> parse(utterance, resp));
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

		JSONArray actions = o.optJSONArray("actions");
		if (actions != null) return parseActions(utterance, actions, o.optString("reply", ""));

		// The single intent form, which some models keep to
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

	private static NluResult parseActions(String utterance, JSONArray actions, String reply) {
		List<NluResult.Step> steps = new ArrayList<>();
		for (int i = 0; (i < actions.length()) && (steps.size() < MAX_STEPS); i++) {
			JSONObject a = actions.optJSONObject(i);
			if (a == null) continue;
			AiActions.Action action = AiActions.get(a.optString("name", ""));
			if (action == null) continue;
			steps.add(new NluResult.Step(action.name, text(a, "value"), text(a, "kind")));
		}
		if (!steps.isEmpty()) return new NluResult(steps, utterance);

		boolean chat = (actions.length() == 0) && !reply.isBlank();
		Map<String, String> slots = new HashMap<>();
		if (chat) slots.put(NluResult.SLOT_REPLY, reply);
		return new NluResult(chat ? NluResult.Intent.CHAT : NluResult.Intent.UNKNOWN, slots, 0.8f,
				utterance, false);
	}

	/** A value on one line and of a sane length; empty if there is none. */
	private static String text(JSONObject o, String name) {
		if (o.isNull(name)) return "";
		String v = o.optString(name, "").replaceAll("\\s+", " ").trim();
		return (v.length() > 100) ? v.substring(0, 100).trim() : v;
	}

	@Override
	public FutureSupplier<String> chat(@NonNull String utterance,
																		 @NonNull List<ConversationManager.Turn> history) {
		if (!isAvailable()) return failed(new IllegalStateException("Cloud provider is not configured"));
		String key = cfg.getStringPref(CLOUD_KEY).trim();
		String url = endpoint(cfg.getStringPref(CLOUD_URL));
		String model = model(url, cfg.getStringPref(CLOUD_MODEL));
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
			body.put("max_tokens", MAX_TOKENS);
			body.put("messages", msgs);
			return cfg.postJson(url, body.toString(), timeout)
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
				o.responseTimeout = timeoutSec; // HttpConnection counts in seconds
				o.sslEngine = NetworkConfig::verifyingSslEngine;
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
				int status = resp.getStatusCode();
				if (status != HttpStatusCode.OK) {
					// Read the body: it says what is wrong and keeps the connection usable
					return resp.getPayload((bb, perr) -> {
						String detail = (perr == null) ? errorDetail(text(bb)) : "";
						IOException ex = new IOException("HTTP " + status +
								(detail.isEmpty() ? "" : ": " + detail));
						p.completeExceptionally(ex);
						return completedVoid();
					});
				}
				return resp.getPayload((bb, perr) -> {
					if (perr != null) {
						p.completeExceptionally(perr);
						return failed(perr);
					}
					try {
						p.complete(text(bb));
					} catch (Exception e) {
						p.completeExceptionally(e);
						return failed(e);
					}
					return completedVoid();
				});
			});

			return p.main();
		}

		private static String text(ByteBuffer bb) {
			if (!bb.hasRemaining()) return "";
			bb = IoUtils.getFrom(bb);
			return new String(bb.array(), bb.arrayOffset(), bb.remaining(), UTF_8);
		}

		/** The shared HTTP client accepts any certificate - not acceptable for an API key. */
		private static SSLEngine verifyingSslEngine(String host, int port) {
			try {
				SSLEngine engine = SSLContext.getDefault().createSSLEngine(host, port);
				engine.setUseClientMode(true);
				SSLParameters params = engine.getSSLParameters();
				params.setEndpointIdentificationAlgorithm("HTTPS");
				engine.setSSLParameters(params);
				return engine;
			} catch (NoSuchAlgorithmException ex) {
				throw new IllegalStateException(ex);
			}
		}
	}

	/** The message of an error response: {"error":{"message":..}}, possibly inside an array. */
	@NonNull
	static String errorDetail(@NonNull String body) {
		try {
			String s = body.trim();
			JSONObject o = s.startsWith("[") ? new JSONArray(s).getJSONObject(0) : new JSONObject(s);
			String m = o.getJSONObject("error").getString("message");
			return (m.length() > 200) ? m.substring(0, 200) + "..." : m;
		} catch (Exception e) {
			return "";
		}
	}
}
