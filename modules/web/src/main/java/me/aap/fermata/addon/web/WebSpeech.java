package me.aap.fermata.addon.web;

import android.content.Context;
import android.media.AudioAttributes;
import android.speech.tts.TextToSpeech;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import me.aap.utils.log.Log;

/**
 * Text to speech for the web pages: the spoken feedback of the voice commands and reading the pages
 * aloud.
 */
public final class WebSpeech {
	private static final List<Pending> waiting = new ArrayList<>();
	private static TextToSpeech tts;
	private static boolean ready;
	private static boolean failed;
	private static int id;

	private WebSpeech() {
	}

	/** Says the text, replacing what is being said. */
	public static synchronized void speak(Context ctx, String text) {
		speak(ctx, text, false);
	}

	/**
	 * Says the text.
	 *
	 * @param queue add it to what is being said, instead of replacing it
	 */
	public static synchronized void speak(Context ctx, String text, boolean queue) {
		if ((text == null) || text.isBlank() || failed) return;

		if (!ready) {
			waiting.add(new Pending(text, queue));
			if (tts == null) init(ctx.getApplicationContext());
			return;
		}

		say(text, queue);
	}

	/** Stops talking. */
	public static synchronized void stop() {
		waiting.clear();
		if (ready && (tts != null)) tts.stop();
	}

	public static synchronized boolean isSpeaking() {
		return ready && (tts != null) && tts.isSpeaking();
	}

	private static void init(Context ctx) {
		try {
			tts = new TextToSpeech(ctx, status -> {
				synchronized (WebSpeech.class) {
					if (status != TextToSpeech.SUCCESS) {
						Log.e("Text to speech failed to start: " + status);
						failed = true;
						waiting.clear();
						return;
					}

					try {
						// Navigation prompts are what car systems expect to hear over the music
						tts.setAudioAttributes(new AudioAttributes.Builder()
								.setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
								.setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
						tts.setLanguage(Locale.getDefault());
					} catch (Exception ex) {
						Log.e(ex, "Failed to configure text to speech");
					}

					ready = true;
					for (Pending p : waiting) {
						say(p.text, p.queue);
					}
					waiting.clear();
				}
			});
		} catch (Exception ex) {
			Log.e(ex, "Failed to create text to speech");
			failed = true;
		}
	}

	private static void say(String text, boolean queue) {
		// The engines refuse long texts: say them in parts
		int max = Math.max(500, Math.min(3000, TextToSpeech.getMaxSpeechInputLength() - 200));
		boolean first = !queue;

		for (String part : split(text, max)) {
			int mode = first ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD;
			first = false;
			tts.speak(part, mode, null, "fermata-web-" + (++id));
		}
	}

	private static List<String> split(String text, int max) {
		List<String> parts = new ArrayList<>();
		String t = text.trim();

		while (t.length() > max) {
			int i = t.lastIndexOf(". ", max);
			if (i < max / 2) i = t.lastIndexOf(' ', max);
			if (i <= 0) i = max - 1;
			parts.add(t.substring(0, i + 1).trim());
			t = t.substring(i + 1).trim();
		}

		if (!t.isEmpty()) parts.add(t);
		return parts;
	}

	private static final class Pending {
		final String text;
		final boolean queue;

		Pending(String text, boolean queue) {
			this.text = text;
			this.queue = queue;
		}
	}
}
