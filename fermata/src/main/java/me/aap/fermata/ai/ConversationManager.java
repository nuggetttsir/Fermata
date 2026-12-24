package me.aap.fermata.ai;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import me.aap.utils.log.Log;

/**
 * Keeps the conversation going: pending questions ("What kind of podcast?"), the last search
 * results (for "play the second one") and the recent turns. Pure Java - unit-testable.
 *
 * @author Fermata AI assistant
 */
public class ConversationManager {

	/** One conversation turn. */
	public static final class Turn {
		public final boolean user;
		public final String text;
		public final long time;

		public Turn(boolean user, String text, long time) {
			this.user = user;
			this.text = text;
			this.time = time;
		}
	}

	/** A pending question asked by the assistant, waiting for the user's answer. */
	public static final class PendingQuestion {
		public final NluResult.Intent onConfirm;   // intent to run when the user says yes / adds info
		public final String kind;                  // missing slot name (e.g. "kind" or "query")
		public final long askedAt;

		PendingQuestion(NluResult.Intent onConfirm, String kind) {
			this.onConfirm = onConfirm;
			this.kind = kind;
			this.askedAt = System.currentTimeMillis();
		}
	}

	private static final long PENDING_TTL = 60_000L; // a pending question lives for a minute
	private static final int MAX_TURNS = 12;

	private final List<Turn> turns = new ArrayList<>();
	private final List<Object> lastResults = new ArrayList<>(); // displayed result items, for ordinals
	private PendingQuestion pending;
	private String lastUtterance;

	public synchronized void addUserTurn(@NonNull String text) {
		turns.add(new Turn(true, text, System.currentTimeMillis()));
		trim();
		lastUtterance = text;
	}

	public synchronized void addAssistantTurn(@NonNull String text) {
		turns.add(new Turn(false, text, System.currentTimeMillis()));
		trim();
	}

	private void trim() {
		while (turns.size() > MAX_TURNS) turns.remove(0);
	}

	public synchronized void setPending(@Nullable NluResult.Intent onConfirm, @Nullable String kind) {
		pending = (onConfirm == null) ? null : new PendingQuestion(onConfirm, kind);
	}

	public synchronized boolean hasPending() {
		return (pending != null) && ((System.currentTimeMillis() - pending.askedAt) < PENDING_TTL);
	}

	public synchronized PendingQuestion getPending() {
		return hasPending() ? pending : null;
	}

	public synchronized void clearPending() {
		pending = null;
	}

	/** Remembers the items the assistant has just shown (search results, recommendations). */
	public synchronized <T> void setLastResults(@NonNull List<T> items) {
		lastResults.clear();
		lastResults.addAll(items);
	}

	public synchronized List<Object> getLastResults() {
		return new ArrayList<>(lastResults);
	}

	public synchronized void clearLastResults() {
		lastResults.clear();
	}

	public synchronized List<Turn> getHistory() {
		return new ArrayList<>(turns);
	}

	public synchronized void clear() {
		turns.clear();
		lastResults.clear();
		pending = null;
		lastUtterance = null;
	}

	/**
	 * Resolves a raw utterance against the conversation context:
	 * <ul>
	 *   <li>"the second one" / "play 3" while results are shown → {@code ordinal} slot on the
	 *       previous media intent</li>
	 *   <li>an answer fragment ("something educational") to a pending question → fills the
	 *       missing slot of the pending intent</li>
	 *   <li>"more" → repeats the last search-like intent</li>
	 * </ul>
	 *
	 * @return the utterance to actually run through NLU, possibly rewritten, plus pre-set slots
	 */
	public synchronized Resolution resolve(@NonNull String utterance) {
		String input = RuleBasedNlu.clean(utterance);
		if (input.isEmpty()) return new Resolution(utterance, null);

		// Ordinal references into the last results
		Integer ordinal = ordinal(input);
		if ((ordinal != null) && !lastResults.isEmpty()) {
			if ((ordinal < 1) || (ordinal > lastResults.size())) {
				return new Resolution(utterance, null);
			}
			Map<String, String> slots = new HashMap<>(2);
			slots.put(NluResult.SLOT_ORDINAL, String.valueOf(ordinal));
			NluResult.Intent prev = lastMediaIntent();
			return new Resolution(null, new NluResult(
					(prev == null) ? NluResult.Intent.PLAY : prev, slots, 0.9f, utterance, true));
		}

		// Answers to a pending question
		if (hasPending()) {
			PendingQuestion q = pending;
			clearPending();
			// "more" repeats the pending or last search
			if (input.equals("more") || input.equals("more results") || input.equals("next results")) {
				return new Resolution(null, new NluResult(NluResult.Intent.SEARCH,
						Map.of(NluResult.SLOT_QUERY, ""), 0.9f, utterance, true));
			}
			if ((q.kind != null) && !isBareConfirmOrDeny(input)) {
				Map<String, String> slots = new HashMap<>(4);
				if (NluResult.SLOT_KIND.equals(q.kind)) {
					slots.put(NluResult.SLOT_QUERY, input);
					slots.put(NluResult.SLOT_KIND, input);
				} else {
					slots.put(q.kind, input);
				}
				return new Resolution(null, new NluResult(q.onConfirm, slots, 0.8f, utterance, true));
			}
		}

		return new Resolution(utterance, null);
	}

	private static boolean isBareConfirmOrDeny(String input) {
		return input.equals("yes") || input.equals("no") || input.equals("ok") || input.equals("cancel") ||
				input.equals("nope") || input.equals("yeah");
	}

	/** The intent to re-run when the user picks an ordinal from the shown results. */
	@NonNull
	private static NluResult.Intent lastMediaIntent() {
		return NluResult.Intent.PLAY;
	}

	/** "the second one", "2nd", "number three", "play 4" → 1-based ordinal, or null. */
	@Nullable
	static Integer ordinal(@NonNull String input) {
		if (!lastResultsPattern(input)) return null;
		// Ordinal words win: "the second one" must not be confused with "one"
		int w = RuleBasedNlu.ordinalWord(input);
		if (w > 0) return w;
		String n = input.replaceAll(".*?(\\d+).*", "$1");
		if (n.equals(input)) {
			// plain number words: "play three"
			String[] words = {"one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten"};
			for (int i = 0; i < words.length; i++) {
				if (input.matches(".*\\b" + words[i] + "\\b.*")) return i + 1;
			}
			return null;
		}
		try {
			return Integer.parseInt(n);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static boolean lastResultsPattern(String input) {
		return input.matches(".*\\b(?:the )?(?:first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth|one|two|three|four|five|six|seven|eight|nine|ten|\\d+)(?:st|nd|rd|th)? one\\b.*") ||
				input.matches(".*\\b(?:number|no\\.?|item|result)\\s*\\d+\\b.*") ||
				input.matches("\\b(?:play|open|start)\\s+\\d+\\b") ||
				input.matches(".*\\b\\d+(?:st|nd|rd|th)\\b.*");
	}

	@Nullable
	public synchronized String getLastUtterance() {
		return lastUtterance;
	}

	/** The result of {@link #resolve(String)}. */
	public static final class Resolution {
		/** The utterance to pass to NLU, or null when {@link #direct} is set. */
		@Nullable
		public final String utterance;
		/** A fully formed result that skips NLU (ordinal pick, pending-question answer). */
		@Nullable
		public final NluResult direct;

		Resolution(@Nullable String utterance, @Nullable NluResult direct) {
			this.utterance = utterance;
			this.direct = direct;
		}

		public boolean isDirect() {
			return direct != null;
		}
	}
}
