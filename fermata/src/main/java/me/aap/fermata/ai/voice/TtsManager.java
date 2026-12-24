package me.aap.fermata.ai.voice;

import android.content.Context;

import java.util.Locale;

import androidx.annotation.NonNull;

import me.aap.fermata.ai.AssistantPrefs;
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.voice.TextToSpeech;

/**
 * Text-to-speech manager of the AI assistant, backed by the platform TTS engine through
 * {@code me.aap.utils.voice.TextToSpeech}. Failures are reported honestly - the caller
 * receives a failed future and the UI falls back to the text display.
 *
 * @author Fermata AI assistant
 */
public class TtsManager implements AssistantPrefs {

	private final PreferenceStore store;
	private TextToSpeech tts;
	private Locale lang;
	private volatile boolean speaking;

	public TtsManager(@NonNull PreferenceStore store) {
		this.store = store;
	}

	public boolean isEnabled() {
		return store.getBooleanPref(TTS_ENABLED);
	}

	public boolean isSpeaking() {
		return speaking;
	}

	/**
	 * Speaks the text aloud. Completes when the utterance is done (or immediately failed).
	 * When TTS is disabled in the settings, completes silently with {@code false}.
	 */
	@NonNull
	public synchronized FutureSupplier<Boolean> speak(@NonNull Context ctx, @NonNull String text) {
		if (!isEnabled() || text.isBlank()) return Completed.completed(Boolean.FALSE);
		Locale l = locale();
		if ((tts == null) || !l.equals(lang)) {
			close();
			FutureSupplier<TextToSpeech> f = TextToSpeech.create(ctx, l);
			return f.then(t -> {
				tts = t;
				lang = l;
				return doSpeak(text);
			}).onFailure(e -> Log.e(e, "TTS init failed"));
		}
		return doSpeak(text);
	}

	private FutureSupplier<Boolean> doSpeak(String text) {
		TextToSpeech t = tts;
		if (t == null) return Completed.failed(new IllegalStateException("TTS is not initialized"));
		speaking = true;
		return t.<Object>speak(text).map(v -> Boolean.TRUE)
				.onCompletion((v, fail) -> speaking = false)
				.onFailure(e -> {
					Log.e(e, "TTS speak failed");
					speaking = false;
				});
	}

	public synchronized void stop() {
		TextToSpeech t = tts;
		if (t != null) {
			try {
				t.stop();
			} catch (Exception e) {
				Log.d(e);
			}
		}
		speaking = false;
	}

	public synchronized void close() {
		stop();
		TextToSpeech t = tts;
		tts = null;
		lang = null;
		if (t != null) {
			try {
				t.close();
			} catch (Exception e) {
				Log.d(e);
			}
		}
	}

	@NonNull
	private Locale locale() {
		String tag = store.getStringPref(STT_LANG);
		return ((tag == null) || tag.isBlank()) ? Locale.getDefault() : Locale.forLanguageTag(tag);
	}
}
