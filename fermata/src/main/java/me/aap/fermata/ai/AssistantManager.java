package me.aap.fermata.ai;

import android.content.Context;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import me.aap.fermata.ai.voice.SpeechRecognitionManager;
import me.aap.utils.async.Promise;
import me.aap.fermata.ui.fragment.MainActivityFragment;
import me.aap.fermata.R;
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
	private OpenAiCompatProvider cloud;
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
				// The car screen can't show the permission request
				if (delegate.isCarActivityNotMirror()) {
					return me.aap.utils.async.Completed.completed(
							new int[]{android.content.pm.PackageManager.PERMISSION_GRANTED});
				}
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

		// An answer to a pending question is taken as a whole
		List<String> parts = (conversation.getPending() == null) ?
				ScreenCommands.split(text) : java.util.Collections.singletonList(text);
		if (parts.isEmpty()) parts = java.util.Collections.singletonList(text);
		return runParts(parts, 0, voice);
	}

	// ------------------------------------------------------------------ several commands

	private boolean abortChain;

	private FutureSupplier<String> runParts(List<String> parts, int i, boolean voice) {
		String part = parts.get(i);
		int next = i + 1;
		boolean onPage = (activeWebPage() != null) && ScreenCommands.isWebCommand(part);
		// Commands of a web page go to it together: it waits for each one to take effect
		if (onPage) {
			StringBuilder sb = new StringBuilder(part);
			while ((next < parts.size()) && ScreenCommands.isWebCommand(parts.get(next))) {
				sb.append(" and then ").append(parts.get(next++));
			}
			part = sb.toString();
		}

		abortChain = false;
		FutureSupplier<String> step = runLocal(part, voice);
		if (step == null) {
			ConversationManager.Resolution res = conversation.resolve(part);
			step = res.isDirect() ? execute(res.direct, voice) : understand(res.utterance, voice);
		}
		if (next >= parts.size()) return step;

		int n = next;
		long delay = onPage ? 4000 : 1000;
		Promise<String> p = new Promise<>();
		step.onCompletion((r, err) -> {
			if ((err != null) || abortChain) {
				p.complete(r);
				return;
			}
			delegate.getHandler().postDelayed(() -> runParts(parts, n, voice).onCompletion((r2, err2) -> {
				if (err2 != null) p.completeExceptionally(err2);
				else p.complete(r2);
			}), delay);
		});
		return p;
	}

	/** Runs a command that controls the screen, or returns null if it's not one. */
	@Nullable
	private FutureSupplier<String> runLocal(String part, boolean voice) {
		MainActivityFragment web = activeWebPage();
		String grid = ScreenCommands.grid(part);

		// The pages number their links by themselves
		if ((grid != null) && ((web == null) || grid.equals("grid"))) {
			abortChain = true; // the grid takes the microphone
			delegate.openScreenGrid(grid);
			return note("Say a number, or \"hide\" to close.");
		}

		String section = ScreenCommands.section(part);
		if (section != null) {
			if (controllers.app().showSection(section)) return reply("Opened " + section + ".", voice, false);
			abortChain = true;
			return reply("The " + section + " section is not available right now.", voice, true);
		}

		if ((web != null) && ScreenCommands.isWebCommand(part) && !unknownScroll(web, part)) {
			return toPage(ScreenCommands.clean(part));
		}

		String dir = ScreenCommands.scroll(part);
		if (dir != null) {
			return delegate.swipeScreen(dir) ? note("Scrolled " + dir + ".") :
					reply("I can't scroll this screen.", voice, true);
		}
		if (ScreenCommands.isBack(part)) {
			delegate.onBackPressed();
			return note("Went back.");
		}
		if (ScreenCommands.isMenu(part)) {
			delegate.getNavBarMediator().showMenu(delegate);
			return note("Opened the menu.");
		}
		// Whatever else the voice control of the page understands goes to the page
		if ((web != null) && web.isPageCommand(ScreenCommands.clean(part))) {
			return toPage(ScreenCommands.clean(part));
		}
		return null;
	}

	/** A scroll said in words that the page doesn't know: left to the AI to understand. */
	private static boolean unknownScroll(MainActivityFragment web, String part) {
		String c = ScreenCommands.clean(part);
		return c.startsWith("scroll ") && !c.contains(" and then ") && !web.isPageCommand(c);
	}

	/** An answer that is shown but not spoken, so that it doesn't talk over what was asked for. */
	private FutureSupplier<String> note(String text) {
		conversation.addAssistantTurn(text);
		postMessage(false, text, false);
		setState(State.IDLE);
		return me.aap.utils.async.Completed.completed(text);
	}

	@Nullable
	private MainActivityFragment activeWebPage() {
		MainActivityFragment f = delegate.getActiveMainActivityFragment();
		if (f == null) return null;
		int id = f.getFragmentId();
		return ((id == R.id.youtube_fragment) || (id == R.id.web_browser_fragment)) ? f : null;
	}

	private FutureSupplier<String> toPage(String command) {
		Promise<String> p = new Promise<>();
		deliver(command, 0, p);
		return p;
	}

	/** Waits until the page is ready, then gives it the command. */
	private void deliver(String command, int attempt, Promise<String> p) {
		MainActivityFragment f = activeWebPage();
		if ((f != null) && f.runVoiceText(command)) {
			note("On the page: " + command).onSuccess(p::complete);
			return;
		}
		// A page that is being opened gets more time than one that isn't there at all
		if (attempt >= ((f == null) ? 30 : 80)) {
			Log.e("Failed to give the command to the web page: ", command);
			abortChain = true;
			reply("Open YouTube or the browser first.", false, true).onCompletion((r, err) -> p.complete(r));
			return;
		}
		delegate.getHandler().postDelayed(() -> deliver(command, attempt + 1, p), 100);
	}

	// ------------------------------------------------------------------ actions of the cloud AI

	private final AiActions.Host actionHost = new AiActions.Host() {
		@Override
		public boolean onPage() {
			return activeWebPage() != null;
		}

		@Override
		public FutureSupplier<String> media(@NonNull NluResult.Intent intent,
																				@NonNull java.util.Map<String, String> slots) {
			return execute(new NluResult(intent, slots, 0.8f, "", false), speakStep);
		}

		@Override
		public FutureSupplier<String> screen(@NonNull String command) {
			FutureSupplier<String> done = runLocal(command, speakStep);
			return (done != null) ? done : reply("I can't do that on this screen.", speakStep, true);
		}

		@Override
		public FutureSupplier<String> page(@NonNull String command) {
			return toPage(command);
		}

		@Override
		public FutureSupplier<String> customize(@NonNull String action, @NonNull String value,
																						@NonNull String kind) {
			FermataCustomizer app = new FermataCustomizer(delegate);
			Customizer.Result r;
			try {
				r = switch (action) {
					case "set_setting" -> customizer.set(app, value, kind);
					case "reset_setting" -> customizer.reset(app, value, kind, app::defaultValue);
					case "hide_item" -> customizer.show(app, value, false);
					case "show_item" -> customizer.show(app, value, true);
					case "move_item" -> customizer.move(app, value);
					case "reset_layout" -> customizer.resetLayout(app, value);
					case "set_color" -> customizer.setColor(app, value);
					case "reset_color" -> customizer.resetColor(app, value);
					case "undo_change" -> customizer.undo(app);
					case "list_customizations" -> customizer.list(app);
					default -> null;
				};
			} catch (RuntimeException e) {
				Log.e(e, "Failed to run ", action, ' ', value);
				return reply("I couldn't change that.", speakStep, true);
			}
			return (r == null) ? null : reply(r.message, speakStep, !r.ok);
		}
	};

	/** Shared, so that "undo" still works after the screen is rebuilt by a change. */
	private static final Customizer customizer = new Customizer();

	/** Only the last action of a request is answered aloud. */
	private boolean speakStep;

	private void runSteps(List<NluResult.Step> steps, int i, boolean voice, Promise<String> p) {
		if (i == 0) {
			customizer.beginRequest();
			// A new theme or nav bar position rebuilds the screen, so these go last
			steps = new ArrayList<>(steps);
			steps.sort(java.util.Comparator.comparing(
					s -> Customizer.rebuildsScreen(s.name, s.value)));
		}
		List<NluResult.Step> run = steps;
		NluResult.Step step = run.get(i);
		AiActions.Action action = AiActions.get(step.name);
		boolean last = (i + 1) >= run.size();
		speakStep = voice && last;
		abortChain = false;
		stopResumeAfter(step.name);
		FutureSupplier<String> done = (action == null) ? null : action.run(actionHost, step);
		if (done == null) {
			done = reply("I didn't get the details for " + step.name.replace('_', ' ') + ".", speakStep,
					true);
		}
		done.onCompletion((r, err) -> {
			if (err != null) {
				p.completeExceptionally(err);
			} else if (last || abortChain) {
				p.complete(r);
			} else {
				long delay = (action == null) ? AiActions.FAST : action.settle;
				delegate.getHandler().postDelayed(() -> runSteps(run, i + 1, voice, p), delay);
			}
		});
	}

	/** What was paused for listening must not come back after a pause or after other media. */
	private void stopResumeAfter(String action) {
		switch (action) {
			case "pause", "stop" -> resumeMedia = resumeWeb = false;
			case "play", "play_favorites", "resume_last", "tv", "open_section", "page_search",
					"open_website", "click", "open_result", "open_bookmark", "page_back",
					"next_page", "next", "previous" -> resumeWeb = false;
			default -> {
			}
		}
	}

	// ------------------------------------------------------------------ talk (key binding)

	private int talkSession;
	private int talkCount;
	private int talkErrors;
	private boolean resumeMedia;
	private boolean resumeWeb;

	/**
	 * Starts a spoken conversation from any screen, or ends the one that is going on. It keeps
	 * listening until "stop listening" is said, nothing is heard or something starts playing.
	 */
	public void toggleTalk() {
		if (talkSession != 0) {
			speech.cancel();
			tts.stop();
			endTalk();
			return;
		}
		if (!isEnabled()) {
			controllers.app().showTransient("The AI assistant is disabled in the settings.");
			return;
		}
		if (state == State.LISTENING) speech.cancel();
		talkSession = ++talkCount;
		delegate.pauseWakeWord();
		MediaSessionCallback cb = delegate.getMediaSessionCallback();
		resumeMedia = cb.isPlaying();
		resumeWeb = false;
		if (resumeMedia) cb.onPause();
		else if (cb.isWebAudioActive()) resumeWeb = cb.pauseWebAudio();
		listenTurn(talkSession);
	}

	private void listenTurn(int session) {
		setState(State.LISTENING);
		controllers.app().showTransient("Listening\u2026 say \"stop listening\" to finish");
		speech.listen().main().onCompletion((r, err) -> {
			if (session != talkSession) return;
			boolean failed = (err != null) || (r == null) || (r.error != null);
			if (!failed && !r.text.isEmpty() && (conversation.getPending() == null) &&
					ScreenCommands.clean(r.text).equals("stop listening")) {
				endTalk();
				return;
			}
			// Silence and failures don't end the talk: listen again, unless it keeps failing
			if (failed || r.cancelled || r.noSpeech || r.text.isEmpty()) {
				talkErrors = failed ? talkErrors + 1 : 0;
				if (talkErrors > 8) {
					if ((r != null) && (r.error != null)) controllers.app().showTransient(r.error);
					endTalk();
				} else {
					delegate.getHandler().postDelayed(() -> {
						if (session == talkSession) listenTurn(session);
					}, failed ? 1000 : 250);
				}
				return;
			}
			talkErrors = 0;

			String said = ScreenCommands.clean(r.text);
			if (said.matches("(?:pause|stop|hold on|wait)\\b.*")) resumeMedia = resumeWeb = false;
			// Don't restart the old video over a page that has been asked to change
			if (ScreenCommands.isWebCommand(said) || (ScreenCommands.section(said) != null)) resumeWeb = false;
			controllers.app().showTransient(r.text);

			processText(r.text, true).main().onCompletion((answer, fail) -> {
				if (session != talkSession) return;
				if ((answer != null) && !answer.isEmpty()) controllers.app().showTransient(answer);
				MediaSessionCallback cb = delegate.getMediaSessionCallback();
				// What was started now replaces what was paused for listening
				if (cb.isPlaying() || cb.isWebAudioActive()) resumeMedia = resumeWeb = false;
				// The grid takes the microphone
				if (ScreenCommands.grid(said) != null) endTalk();
				else listenTurn(session);
			});
		});
	}

	/** Tells whether the spoken conversation is going on, with the microphone in use. */
	public boolean isTalking() {
		return talkSession != 0;
	}

	/** Ends the talk, if there is one. */
	public void stopTalk() {
		if (talkSession != 0) toggleTalk();
	}

	private void endTalk() {
		talkSession = 0;
		setState(State.IDLE);
		if (resumeMedia && !delegate.getMediaSessionCallback().isPlaying()) {
			delegate.getMediaSessionCallback().onPlay();
		} else if (resumeWeb) {
			MainActivityFragment f = activeWebPage();
			if (f != null) f.runVoiceText("play");
		}
		resumeMedia = resumeWeb = false;
		delegate.resumeWakeWord();
	}

	private FutureSupplier<String> understand(String utterance, boolean voice) {
		if (cloud != null) cloud.setScreen(screenName());
		return providers.understand(utterance, conversation.getHistory()).then(nlu -> execute(nlu, voice),
				e -> {
					Log.e(e, "NLU failed");
					return reply("Sorry, I could not process that request.", voice, false);
				});
	}

	private String screenName() {
		MainActivityFragment f = activeWebPage();
		if (f == null) return "the app (not a web page)";
		return (f.getFragmentId() == R.id.youtube_fragment) ? "the YouTube page" : "a browser page";
	}

	private FutureSupplier<String> execute(NluResult nlu, boolean voice) {
		if (nlu.intent == NluResult.Intent.ACTIONS) {
			Promise<String> p = new Promise<>();
			delegate.getHandler().post(() -> runSteps(nlu.steps, 0, voice, p));
			return p;
		}
		if (nlu.intent == NluResult.Intent.SCREEN) {
			String command = nlu.slot("command");
			Promise<String> p = new Promise<>();
			// The answer of the cloud arrives on a network thread, the screen is changed on the main one
			delegate.getHandler().post(() -> {
				FutureSupplier<String> done = (command == null) ? null : runLocal(command, voice);
				if (done == null) done = reply("I can't do that on this screen.", voice, true);
				done.onCompletion((r, err) -> p.complete(r));
			});
			return p;
		}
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
		cloud = new OpenAiCompatProvider(new OpenAiCompatProvider.NetworkConfig(store));
		providers.setCloudProvider(cloud);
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
