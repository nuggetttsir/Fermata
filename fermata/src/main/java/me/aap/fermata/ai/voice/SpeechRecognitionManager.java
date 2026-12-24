package me.aap.fermata.ai.voice;

import static android.Manifest.permission.RECORD_AUDIO;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;

import android.content.Context;
import android.speech.SpeechRecognizer;

import java.util.List;
import java.util.Locale;

import androidx.annotation.NonNull;

import me.aap.fermata.ai.AssistantPrefs;
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.function.BooleanSupplier;
import me.aap.utils.function.Supplier;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore.Pref;
import me.aap.utils.voice.SpeechToText;

/**
 * Speech recognition manager of the AI assistant. Wraps the platform {@link SpeechRecognizer}
 * (which, inside Fermata, is the local whisper.cpp powered {@code SpeechRecognitionService}),
 * handles the microphone permission, errors, timeouts and cancellation.
 *
 * @author Fermata AI assistant
 */
public class SpeechRecognitionManager implements AssistantPrefs {

	/** Outcome of one listening session. */
	public static final class Recognition {
		public final String text;          // empty when nothing was heard
		public final boolean noSpeech;     // true - timeout / no match, not an error
		public final boolean cancelled;
		public final String error;         // human readable failure, null on success

		Recognition(String text, boolean noSpeech, boolean cancelled, String error) {
			this.text = text;
			this.noSpeech = noSpeech;
			this.cancelled = cancelled;
			this.error = error;
		}
	}

	/** Supplies the context and the permission check, so the manager stays testable. */
	public interface Owner extends AssistantPrefs {
		@NonNull
		Context getContext();

		boolean getBooleanPref(Pref<BooleanSupplier> pref);

		String getStringPref(Pref<Supplier<String>> pref);

		/** Asks for RECORD_AUDIO when missing; completes with the grant results. */
		@NonNull
		FutureSupplier<int[]> requestMicPermission();

		void cancelRequested();
	}

	private static final long TIMEOUT_MS = 12_000;

	private final Owner owner;
	private SpeechToText stt;
	private volatile boolean listening;

	public SpeechRecognitionManager(@NonNull Owner owner) {
		this.owner = owner;
	}

	public boolean isListening() {
		return listening;
	}

	/** Cancels an ongoing listening session. */
	public void cancel() {
		owner.cancelRequested();
		stop();
	}

	private void stop() {
		SpeechToText s = stt;
		stt = null;
		if (s != null) {
			try {
				s.close();
			} catch (Exception e) {
				Log.d(e);
			}
		}
		listening = false;
	}

	/**
	 * Listens once and returns the recognized text. Never throws; all failures come back in
	 * {@link Recognition}.
	 */
	@NonNull
	public FutureSupplier<Recognition> listen() {
		if (listening) return Completed.completed(new Recognition("", false, false, null));
		if (!SpeechRecognizer.isRecognitionAvailable(owner.getContext())) {
			return Completed.completed(new Recognition("", false, false,
					"Speech recognition is not available on this device."));
		}
		return owner.requestMicPermission().then(grants -> {
			if ((grants == null) || (grants.length == 0) || (grants[0] != PERMISSION_GRANTED)) {
				return Completed.completed(new Recognition("", false, false,
						"I need the microphone permission to hear you. Enable it in the app settings."));
			}
			return startRecognition();
		});
	}

	private FutureSupplier<Recognition> startRecognition() {
		String lang = owner.getStringPref(STT_LANG);
		Locale locale = ((lang == null) || lang.isBlank()) ? Locale.getDefault() : Locale.forLanguageTag(lang);
		SpeechToText s;
		try {
			s = new SpeechToText(owner.getContext(), locale);
		} catch (Exception e) {
			Log.e(e, "Failed to create SpeechRecognizer");
			return Completed.completed(new Recognition("", false, false,
					"Speech recognition could not start: " + e.getMessage()));
		}
		stt = s;
		listening = true;

		FutureSupplier<SpeechToText.Result<String>> f = s.<String>recognize(null)
				.timeout(TIMEOUT_MS, () -> {
					Log.d("Speech recognition timed out");
					return new SpeechToText.Result<>(null);
				});

		return f.map(r -> {
			stop();
			return toRecognition(r);
		}).onCompletion((r, fail) -> {
			if (fail != null) stop();
		});
	}

	@NonNull
	private Recognition toRecognition(SpeechToText.Result<String> r) {
		if (r == null) return new Recognition("", true, false, null);
		List<String> texts = r.getText();
		if ((texts == null) || texts.isEmpty() || (texts.get(0) == null) || texts.get(0).isBlank()) {
			return new Recognition("", true, false, null);
		}
		return new Recognition(texts.get(0).trim(), false, false, null);
	}

	/** Maps a raw recognizer error code to a spoken explanation. */
	@NonNull
	public static String errorText(int code) {
		return switch (code) {
			case SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
					"I didn't hear anything.";
			case SpeechRecognizer.ERROR_AUDIO -> "There was a problem with the microphone.";
			case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
					"I need the microphone permission to hear you.";
			case SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
					"The speech service is unreachable right now.";
			case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
					SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
					"The selected speech language is not available.";
			case SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "I am still listening - try again in a second.";
			case SpeechRecognizer.ERROR_SERVER -> "The speech service failed.";
			default -> "Speech recognition failed (code " + code + ").";
		};
	}
}
