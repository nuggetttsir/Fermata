package me.aap.fermata.ai;

import android.content.Context;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import me.aap.fermata.ai.voice.SpeechRecognitionManager;
import me.aap.fermata.ai.voice.TtsManager;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.function.BooleanSupplier;
import me.aap.utils.function.IntSupplier;
import me.aap.utils.function.Supplier;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;

/**
 * The AI Assistant Manager - the single entry point of the Fermata AI engine.
 * <p>
 * Pipeline for every request:
 * <pre>text/speech → conversation resolution → NLU (cloud, offline fallback) →
 * validated command execution → spoken + visual reply → memory update</pre>
 * <p>
 * Design rules enforced here:
 * <ul>
 *   <li>all heavy work happens off the main thread ({@code App.get().execute()}),</li>
 *   <li>playback is never interrupted by the assistant itself,</li>
 *   <li>duplicate requests within a short window are ignored,</li>
 *   <li>every state change is broadcast to the UI listeners.</li>
 * </ul>
 *
 * @author Fermata AI assistant
 */
public class AssistantManager implements AssistantPrefs {

	public enum State {IDLE, LISTENING, PROCESSING, SPEAKING}

	/** One conversation message shown in the assistant UI. */
	public static final class Message {
		public final boolean fromUser;
		@NonNull
		public final String text;
		public final long time;
		public final boolean error;

		Message(boolean fromUser, @NonNull String text, boolean error) {
			this.fromUser = fromUser;
			this.text = text;
			this.error = error;
			this.time = System.currentTimeMillis();
		}
	}

	/** UI listener of the assistant state and conversation. */
	public interface Listener {
		default void onStateChanged(@NonNull State state) {
		}

		default void onMessage(@NonNull Message m, int index) {
		}

		default void onProviderChanged(@NonNull String name) {
		}
	}

	private final MainActivityDelegate delegate;
	private final ConversationManager conversation = new ConversationManager();
	private final AiMemory memory;
	private final ContextManager contextManager;
	private final FermataControllers controllers;
	private final CommandExecutor executor;
	private final ProviderManager providers;
	private final SpeechRecognitionManager speech;
	private final TtsManager tts;
	private final PreferenceStore store;

	private final List<Message> messages = new ArrayList<>();
	private final List<ListenerRef> listeners = new ArrayList<>();
	private volatile State state = State.IDLE;
	private long lastRequestTime;
	private String lastRequestText;
	private final MediaSessionCallback.Listener playbackListener = new PlaybackLearningListener();

	public AssistantManager(@NonNull MainActivityDelegate delegate) {
		this.delegate = delegate;
		this.store = me.aap.fermata.FermataApplication.get().getPreferenceStore();
		this.memory = new AiMemory(store);
		this.controllers = new FermataControllers(delegate);
		this.contextManager = new ContextManager(new ContextManager.Owner() {
			@Override
			@NonNull
			public Context getContext() {
				return delegate.getContext();
			}

			@Override
			public boolean isPlaybackActive() {
				try {
					MediaSessionCallback cb = delegate.getMediaSessionCallback();
					return cb.isPlaying() || cb.isWebAudioActive();
				} catch (Exception e) {
					return false;
				}
			}

			@Override
			public boolean getBooleanPref(Pref<BooleanSupplier> pref) {
				return store.getBooleanPref(pref);
			}

			@Override
			public int getIntPref(Pref<IntSupplier> pref) {
				return store.getIntPref(pref);
			}
		});
		this.executor = new CommandExecutor(controllers.playback(), controllers.search(),
				controllers.audio(), controllers.app(),
				new RecommendationEngine(controllers.search(), memory, contextManager,
						() -> controllers.playback().getCurrentTitle()),
				memory, conversation);
		this.providers = new ProviderManager(new ProviderManager.Listener() {
			@Override
			public void onProviderChanged(@NonNull String name) {
				broadcast(l -> l.onProviderChanged(name));
			}

			@Override
			public void onProviderError(@NonNull String message) {
				postMessage(false, "Cloud AI error: " + message, true);
			}
		});
		configureCloudProvider();
		this.speech = new SpeechRecognitionManager(new SpeechRecognitionManager.Owner() {
			@Override
			@NonNull
			public Context getContext() {
				return delegate.getContext();
			}

			@Override
			@NonNull
			public FutureSupplier<int[]> requestMicPermission() {
				return delegate.getAppActivity().checkPermissions(
						android.Manifest.permission.RECORD_AUDIO);
			}

			@Override
			public void cancelRequested() {
			}

			@Override
			public boolean getBooleanPref(Pref<BooleanSupplier> pref) {
				return store.getBooleanPref(pref);
			}

			@Override
			public String getStringPref(Pref<Supplier<String>> pref) {
				return store.getStringPref(pref);
			}
		});
		this.tts = new TtsManager(store);
		// Learn from real playback events (never interrupts or observes the playback otherwise)
		try {
			delegate.getMediaSessionCallback().addBroadcastListener(playbackListener);
		} catch (Exception e) {
			Log.w("Assistant playback learning not available: ", e);
		}
	}

	private static final java.util.Map<MainActivityDelegate, AssistantManager> instances =
			java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

	/** The per-activity instance, or null when the assistant was not started for this activity. */
	@Nullable
	public static AssistantManager get(@NonNull MainActivityDelegate delegate) {
		return instances.get(delegate);
	}

	/** Creates (or returns the existing) per-activity instance. */
	@NonNull
	public static AssistantManager obtain(@NonNull MainActivityDelegate delegate) {
		AssistantManager am = instances.get(delegate);
		if (am != null) return am;
		am = new AssistantManager(delegate);
		instances.put(delegate, am);
		return am;
	}

	// ------------------------------------------------------------------ public API

	public ConversationManager getConversation() {
		return conversation;
	}

	public AiMemory getMemory() {
		return memory;
	}

	public TtsManager getTts() {
		return tts;
	}

	public ProviderManager getProviders() {
		return providers;
	}

	public CommandExecutor getExecutor() {
		return executor;
	}

	public boolean isEnabled() {
		return store.getBooleanPref(ASSISTANT_ENABLED);
	}

	public boolean isCarMode() {
		try {
			return delegate.isCarActivity();
		} catch (Exception e) {
			return false;
		}
	}

	public State getState() {
		return state;
	}

	@NonNull
	public List<Message> getMessages() {
		return new ArrayList<>(messages);
	}

	public void addListener(@NonNull Listener l) {
		synchronized (listeners) {
			listeners.add(new ListenerRef(l));
		}
	}

	public void removeListener(@NonNull Listener l) {
		synchronized (listeners) {
			listeners.removeIf(r -> r.get() == l);
		}
	}

	/** Suggestion chips for the UI. */
	@NonNull
	public List<String> getSuggestions() {
		List<String> l = new ArrayList<>(6);
		l.add("Play my favorite music");
		l.add("Find some relaxing music");
		l.add("Resume where I left off");
		l.add("Find live news channels");
		l.add("Turn the bass down");
		l.add("Recommend something");
		return l;
	}

	// ------------------------------------------------------------------ pipeline

	/** Processes a text request (typed or recognized). Safe to call from any thread. */
	@NonNull
	public FutureSupplier<String> processText(@NonNull String input, boolean voice) {
		String text = input.trim();
		if (text.isEmpty()) return me.aap.utils.async.Completed.completed("");
		if (!isEnabled()) {
			postMessage(false, "The AI assistant is disabled in the settings.", true);
			return me.aap.utils.async.Completed.completed("");
		}

		// Duplicate protection: the same utterance twice in a row within 1.2s
		long now = System.currentTimeMillis();
		String norm = text.toLowerCase(Locale.ROOT);
		if (norm.equals(lastRequestText) && ((now - lastRequestTime) < 1200)) {
			Log.d("Duplicate AI request ignored: ", text);
			return me.aap.utils.async.Completed.completed("");
		}
		lastRequestText = norm;
		lastRequestTime = now;

		postMessage(true, text, false);
		conversation.addUserTurn(text);
		memory.addHistory("ask", text);
		setState(State.PROCESSING);

		ConversationManager.Resolution res = conversation.resolve(text);
		if (res.isDirect()) {
			return execute(res.direct, voice);
		}
		return understand(res.utterance, voice);
	}

	private FutureSupplier<String> understand(String utterance, boolean voice) {
		return providers.understand(utterance, conversation.getHistory()).then(nlu -> execute(nlu, voice),
				e -> {
					Log.e(e, "NLU failed");
					return reply("Sorry, I could not process that request.", voice, false);
				});
	}

	private FutureSupplier<String> execute(NluResult nlu, boolean voice) {
		return executor.execute(nlu).then(outcome -> {
			String spoken = outcome.spoken;
			if (!outcome.success) memory.addHistory("failed", nlu.intent.name());
			// Free-form chat fallback: no answer and the intent is CHAT → live cloud chat
			if (!outcome.success && (nlu.intent == NluResult.Intent.CHAT)) {
				return providers.chat(nlu.utterance, conversation.getHistory()).then(chatReply -> {
					if (chatReply == null) return reply(spoken, voice, false);
					conversation.addAssistantTurn(chatReply);
					return reply(chatReply, voice, false);
				}, e -> reply(spoken, voice, false));
			}
			return reply(spoken, voice, !outcome.success);
		}, e -> {
			Log.e(e, "Command execution failed");
			return reply("Sorry, that command failed.", voice, true);
		});
	}

	private FutureSupplier<String> reply(String text, boolean voice, boolean error) {
		conversation.addAssistantTurn(text);
		postMessage(false, text, error);
		memory.addHistory(error ? "failed" : "reply", text);
		String spoken = text;
		if (spoken.length() > 400) {
			// Keep the spoken answer short; the full text stays on screen
			spoken = spoken.substring(0, 400);
			int cut = spoken.lastIndexOf('.');
			if (cut > 100) spoken = spoken.substring(0, cut + 1);
		}
		// tts.speak() itself checks the TTS_ENABLED preference and completes with false
		// when speech output is off - no failed speaking is ever claimed.
		return tts.speak(delegate.getContext(), spoken).then(v -> {
			setState(State.IDLE);
			return me.aap.utils.async.Completed.completed(text);
		}, e -> {
			Log.e(e, "TTS failed");
			setState(State.IDLE);
			return me.aap.utils.async.Completed.completed(text);
		});
	}

	/** Starts listening and processes what is heard. */
	@NonNull
	public FutureSupplier<String> startListening() {
		if (!isEnabled()) {
			postMessage(false, "The AI assistant is disabled in the settings.", true);
			return me.aap.utils.async.Completed.completed("");
		}
		if (state == State.LISTENING) {
			speech.cancel();
			setState(State.IDLE);
			return me.aap.utils.async.Completed.completed("");
		}
		setState(State.LISTENING);
		return speech.listen().then(r -> {
			if (r.cancelled) {
				setState(State.IDLE);
				return me.aap.utils.async.Completed.completed("");
			}
			if (r.error != null) {
				postMessage(false, r.error, true);
				setState(State.IDLE);
				return tts.speak(delegate.getContext(), r.error).map(v -> "");
			}
			if (r.noSpeech || r.text.isEmpty()) {
				postMessage(false, "I didn't hear anything.", false);
				setState(State.IDLE);
				return tts.speak(delegate.getContext(), "I didn't hear anything.").map(v -> "");
			}
			return processText(r.text, true);
		}, e -> {
			Log.e(e, "Speech recognition failed");
			setState(State.IDLE);
			postMessage(false, "Speech recognition failed.", true);
			return me.aap.utils.async.Completed.completed("");
		});
	}

	public void stopSpeaking() {
		tts.stop();
		if (state == State.SPEAKING) setState(State.IDLE);
	}

	public void clearConversation() {
		conversation.clear();
		messages.clear();
		broadcast(l -> {
			l.onStateChanged(state);
			l.onMessage(new Message(false, "Conversation cleared.", false), -1);
		});
	}

	public void configureCloudProvider() {
		// Always installed: isAvailable() reads the current settings on every request, so
		// changes made on the settings page apply without restarting the app
		providers.setCloudProvider(new OpenAiCompatProvider(new OpenAiCompatProvider.NetworkConfig(store)));
	}

	public void destroy() {
		try {
			delegate.getMediaSessionCallback().removeBroadcastListener(playbackListener);
		} catch (Exception ignore) {
		}
		tts.close();
		speech.cancel();
		synchronized (listeners) {
			listeners.clear();
		}
	}

	/**
	 * Records what actually plays into the memory (favorites, artists, history) - the source
	 * of "you often listen to..." recommendations. playback state only, no content sniffing.
	 */
	private final class PlaybackLearningListener implements MediaSessionCallback.Listener {
		private String lastRecorded;

		@Override
		public void onPlaybackStateChanged(@NonNull MediaSessionCallback cb,
																			 @NonNull android.support.v4.media.session.PlaybackStateCompat s) {
			if (s.getState() != android.support.v4.media.session.PlaybackStateCompat.STATE_PLAYING) return;
			MediaLib.PlayableItem item = cb.getCurrentItem();
			if (item == null) return;
			String name = item.getName();
			if ((name == null) || name.equals(lastRecorded)) return;
			lastRecorded = name;
			String artist = controllers.search().getItemArtist(item);
			memory.recordPlay(name, artist, null, null);
		}
	}

	// ------------------------------------------------------------------ internals

	private void setState(State s) {
		state = s;
		broadcast(l -> l.onStateChanged(s));
	}

	private void postMessage(boolean fromUser, String text, boolean error) {
		Message m = new Message(fromUser, text, error);
		int idx;
		synchronized (messages) {
			messages.add(m);
			idx = messages.size() - 1;
		}
		broadcast(l -> l.onMessage(m, idx));
	}

	private void broadcast(java.util.function.Consumer<Listener> c) {
		List<ListenerRef> snapshot;
		synchronized (listeners) {
			snapshot = new ArrayList<>(listeners);
		}
		for (ListenerRef r : snapshot) {
			Listener l = r.get();
			if (l != null) {
				try {
					c.accept(l);
				} catch (Exception e) {
					Log.e(e, "Assistant listener failed");
				}
			}
		}
	}

	private static final class ListenerRef {
		private final java.lang.ref.WeakReference<Listener> ref;

		ListenerRef(Listener l) {
			this.ref = new java.lang.ref.WeakReference<>(l);
		}

		Listener get() {
			return ref.get();
		}
	}

	@NonNull
	public List<Message> messagesSnapshot() {
		return Collections.unmodifiableList(messages);
	}
}
