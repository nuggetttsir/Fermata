package me.aap.fermata.ai;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * The result of understanding one spoken or typed utterance.
 * <p>
 * An {@link Intent} is a whitelist value - the assistant can never do anything outside of it.
 * The slots carry the arguments extracted from the utterance (search query, number, unit...).
 *
 * @author Fermata AI assistant
 */
public class NluResult {

	/** The actions the assistant is allowed to perform. This is the command whitelist. */
	public enum Intent {
		PLAY,            // play something (slots: query, kind)
		PAUSE,
		RESUME,          // resume the paused playback
		STOP,
		NEXT,
		PREVIOUS,
		SEEK,            // slots: seconds (positive - forward, negative - back)
		SEEK_TO,         // slots: seconds (absolute position)
		SPEED,           // slots: speed
		SEARCH,          // slots: query, kind - search without playing
		OPEN_SECTION,    // slots: section (folders, favorites, playlists, tv, history, settings, assistant)
		RESUME_LAST,     // resume where I left off
		VOLUME,          // slots: volume_delta (can be negative)
		EQUALIZER,       // slots: eq_target (bass|treble|virtualizer), eq_delta or eq_preset
		FAVORITES,       // slots: fav_action (play|show|add|remove), query
		IPTV_PROGRAMS,   // slots: query - what is on / program information
		RECOMMEND,       // slots: kind, subject
		HISTORY,         // show playback history
		MEMORY_MANAGE,   // slots: memory_action (show|clear|forget), subject
		APP_INFO,        // questions about what the assistant can do
		CONFIRM,         // yes / do it - answers a pending question
		DENY,            // no / cancel
		HELP,
		SCREEN,          // slots: command - scroll, click, go back and so on
		ACTIONS,         // one or several actions of AiActions, see steps
		CHAT,            // free-form question, goes to the cloud provider (or is politely declined offline)
		UNKNOWN;

		public boolean isOneOf(Intent... intents) {
			for (Intent i : intents) if (i == this) return true;
			return false;
		}
	}

	public static final String SLOT_QUERY = "query";
	public static final String SLOT_KIND = "kind";         // music|video|podcast|radio|audiobook|news|channel
	public static final String SLOT_SECTION = "section";   // folders|favorites|playlists|tv|history|settings
	public static final String SLOT_SECONDS = "seconds";
	public static final String SLOT_SPEED = "speed";
	public static final String SLOT_VOLUME = "volume";     // may be negative
	public static final String SLOT_EQ_TARGET = "eq_target";   // bass|treble|virtualizer|equalizer
	public static final String SLOT_EQ_DELTA = "eq_delta";     // -1|+1 or a level number
	public static final String SLOT_FAV_ACTION = "fav_action"; // play|show|add|remove
	public static final String SLOT_SUBJECT = "subject";
	public static final String SLOT_ORDINAL = "ordinal";   // 1-based index into the last search results
	public static final String SLOT_MEMORY_ACTION = "memory_action"; // show|clear|forget
	public static final String SLOT_REPLY = "reply";       // conversational reply text (cloud provider)

	/** One action of {@link AiActions} that the cloud AI asked for. */
	public static final class Step {
		@NonNull
		public final String name;
		@NonNull
		public final String value;
		@NonNull
		public final String kind;

		public Step(@NonNull String name, @NonNull String value, @NonNull String kind) {
			this.name = name;
			this.value = value;
			this.kind = kind;
		}
	}

	/** The actions to run, in order. Empty unless the intent is {@link Intent#ACTIONS}. */
	@NonNull
	public final List<Step> steps;
	@NonNull
	public final Intent intent;
	@NonNull
	public final Map<String, String> slots;
	public final float confidence;
	@NonNull
	public final String utterance;
	/** True if this result comes from the offline engine (no network was used). */
	public final boolean offline;

	public NluResult(@NonNull Intent intent, @NonNull String utterance) {
		this(intent, Collections.emptyMap(), 1f, utterance, true);
	}

	public NluResult(@NonNull Intent intent, @Nullable Map<String, String> slots, float confidence,
									 @NonNull String utterance, boolean offline) {
		this.intent = intent;
		this.slots = (slots == null) ? Collections.emptyMap() : slots;
		this.confidence = confidence;
		this.utterance = utterance;
		this.offline = offline;
		this.steps = Collections.emptyList();
	}

	NluResult(@NonNull List<Step> steps, @NonNull String utterance) {
		this.intent = Intent.ACTIONS;
		this.slots = Collections.emptyMap();
		this.confidence = 0.8f;
		this.utterance = utterance;
		this.offline = false;
		this.steps = steps;
	}

	@Nullable
	public String slot(String name) {
		String v = slots.get(name);
		return (v == null) ? null : v.trim();
	}

	public String slotOr(String name, String def) {
		String v = slot(name);
		return ((v == null) || v.isEmpty()) ? def : v;
	}

	@Override
	@NonNull
	public String toString() {
		return "NluResult{intent=" + intent + ", slots=" + slots + ", confidence=" + confidence + '}';
	}
}
