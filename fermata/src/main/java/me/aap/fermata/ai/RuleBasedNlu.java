package me.aap.fermata.ai;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.log.Log;

/**
 * Fully offline, rule-based natural language understanding.
 * <p>
 * Covers the everyday playback, search, favorites, audio and memory requests without any network
 * access. The phrases are matched as whole utterances, so "play" is not confused with a search for
 * the artist "Play". English is always understood; the cloud provider (when configured) handles
 * everything this engine does not recognize.
 *
 * @author Fermata AI assistant
 */
public class RuleBasedNlu implements NluEngine {

	private static final Pattern P_PAUSE = Pattern.compile("^(?:please[ ,]+)?(?:can you[ ,]+)?(?:hold on|wait a moment|pause)(?: (?:the|this)? ?(?:music|video|playback|song|track|it))?$");
	private static final Pattern P_RESUME = Pattern.compile("^(?:please[ ,]+)?(?:go on|carry on|keep going|resume|unpause|continue(?: playing| where i left off)?|start again|play)$");
	private static final Pattern P_STOP = Pattern.compile("^(?:please[ ,]+)?(?:stop(?: (?:playing|the (?:music|video|playback)))?|that's enough)$");
	private static final Pattern P_NEXT = Pattern.compile("^next(?: (?:song|track|video|episode|item|channel|one))?$|^skip(?: (?:this|it|forward))?$|^play (?:the )?next(?: (?:one|episode|song|track|video|item|channel))?$");
	private static final Pattern P_PREV = Pattern.compile("^previous(?: (?:song|track|video|episode|item|channel|one))?$|^go back(?: one)?$|^last (?:song|track)$|^play (?:the )?previous(?: (?:one|episode|song|track|item))?$");
	private static final Pattern P_RESUME_LAST = Pattern.compile("^(?:resume|pick up|continue|go back) (?:where i left off|where i was|what i was (?:listening to|watching|playing))$|^play (?:my )?last (?:played|listened|watched)(?: (?:song|track|item))?$|^resume last$");
	private static final Pattern P_RECOMMEND = Pattern.compile("^(?:recommend(?: me)?(?: something)?|suggest(?: me)?(?: something)?|what (?:should|can) i (?:listen to|watch|play)|find something (?:interesting|good|new|to listen to|to watch)|surprise me|anything good)$");
	private static final Pattern P_HELP = Pattern.compile("^(?:what can you do|help(?: me)?|how do i use (?:this|the assistant)|your commands)$");
	private static final Pattern P_CONFIRM = Pattern.compile("^(?:yes|yeah|yep|sure|ok(?:ay)?|do it|go ahead|please do|sounds good|confirmed)$");
	private static final Pattern P_DENY = Pattern.compile("^(?:no|nope|nah|don't|do not|cancel|forget it|never mind|stop it)$");

	// "play <query>", "find <query>", "search <query>", "put on <query>", "listen to <query>"
	private static final Pattern P_MEDIA_ACTION = Pattern.compile(
			"^(?:play|find|search(?: for)?|look for|put on|open|listen to|watch|show me)(?=[ ]|$)(?<rest>.+)$");
	private static final Pattern P_MEDIA_ACTION_OPT = Pattern.compile(
			"^ (?:the |a |an |some |my )?(?<rest>.+)$");
	private static final Pattern P_SEEK = Pattern.compile(
			"^(?:(?<ff>forward|skip ahead|fast forward|ff)|(?:rewind|go back|skip back|back up))(?: by)? (?<num>\\S+)(?: ?(?<unit>seconds?|secs?|s|minutes?|mins?|m|hours?|h))?$");
	private static final Pattern P_SEEK_TO = Pattern.compile("^(?:jump|go|skip) to(?: the)? (?<num>\\S+)(?: ?(?<unit>seconds?|secs?|minutes?|mins?|hours?|h))?$");
	private static final Pattern P_SPEED = Pattern.compile("^(?:set |change )?(?:the )?(?:playback )?speed (?:to )?(?<num>\\S+)(?: ?x)?$");
	private static final Pattern P_VOLUME_SET = Pattern.compile("^set(?: the)? (?:volume|sound) (?:to |at )?(?<num>\\S+)$");
	private static final Pattern P_VOLUME_BY = Pattern.compile("\\bby (?<num>\\S+)$");
	private static final Pattern P_VOLUME_UP = Pattern.compile("\\b(?:turn (?:the )?(?:volume|sound|it) up|volume up|louder|increase (?:the )?(?:volume|sound)|raise (?:the )?(?:volume|sound))\\b");
	private static final Pattern P_VOLUME_DOWN = Pattern.compile("\\b(?:turn (?:the )?(?:volume|sound|it) down|volume down|quieter|decrease (?:the )?(?:volume|sound)|lower (?:the )?(?:volume|sound))\\b");
	private static final Pattern P_EQ_TARGET = Pattern.compile("\\b(bass|treble|virtualizer|equalizer|equaliser)\\b");
	private static final Pattern P_EQ_UP = Pattern.compile("\\b(turn (?:the )?\\S* ?up|boost|increase|raise|higher|stronger|up a bit)\\b");
	private static final Pattern P_EQ_DOWN = Pattern.compile("\\b(turn (?:the )?\\S* ?down|reduce|decrease|lower|weaker|down a bit)\\b");
	private static final Pattern P_MEMORY_CLEAR = Pattern.compile("\\b(?:clear|erase|wipe|delete)(?: the)? (?:ai |assistant )?(?:memory|history|everything you (?:remember|learned))\\b");
	private static final Pattern P_MEMORY_SHOW = Pattern.compile("\\b(?:what do you (?:remember|know) about me|show(?: me)? (?:my|the) (?:ai )?(?:memory|preferences))\\b");
	private static final Pattern P_FORGET = Pattern.compile("^(?:forget(?: about)?|remove) (?<subject>.+)$");
	private static final Pattern P_IPTV_ON = Pattern.compile("\\b(?:what'?s on|what is on|what'?s playing on|tv program|program information|epg)\\b");
	private static final Pattern P_OPEN_SECTION = Pattern.compile("^(?:open|show|go to|switch to)(?: the)? (?<section>folders?|favorites?|playlists?|tv(?: channels?)?|iptv|history|settings|equalizer|assistant)(?: .*)?$");
	private static final Pattern P_OPEN_WEB = Pattern.compile("^(?:open|show|go to|go on|switch to)(?: the| my)? (?<section>you ?tube|(?:web )?browser)(?: tab| section| page)?$");
	private static final Pattern P_HISTORY = Pattern.compile("\\b(?:playback history|what did i (?:listen|play)|recently played|show(?: me)? (?:my )?history)\\b");
	private static final Pattern P_ORDINAL_WORD = Pattern.compile("\\b(first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth)\\b");

	private static final String[] NUMBER_WORDS = {
			"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
			"eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen",
			"nineteen", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"
	};

	@NonNull
	@Override
	public FutureSupplier<NluResult> understand(@NonNull String utterance,
																								@NonNull List<ConversationManager.Turn> history) {
		String input = clean(utterance);
		if (input.isEmpty()) {
			return Completed.completed(new NluResult(NluResult.Intent.UNKNOWN,
					java.util.Collections.emptyMap(), 0f, utterance, true));
		}
		return Completed.completed(understand(input, utterance));
	}

	private NluResult understand(String input, String original) {
		// Yes / no first - they answer pending assistant questions
		if (P_CONFIRM.matcher(input).matches()) return res(NluResult.Intent.CONFIRM, original, null);
		if (P_DENY.matcher(input).matches()) return res(NluResult.Intent.DENY, original, null);

		// Playback controls - before the media actions, so "pause the music" is not a search
		if (P_PAUSE.matcher(input).matches()) return res(NluResult.Intent.PAUSE, original, null);
		if (P_RESUME.matcher(input).matches()) return res(NluResult.Intent.RESUME, original, null);
		if (P_RESUME_LAST.matcher(input).matches()) return res(NluResult.Intent.RESUME_LAST, original, null);
		if (P_NEXT.matcher(input).matches()) return res(NluResult.Intent.NEXT, original, null);
		if (P_PREV.matcher(input).matches()) return res(NluResult.Intent.PREVIOUS, original, null);
		if (P_STOP.matcher(input).matches()) return res(NluResult.Intent.STOP, original, null);

		// Recommendations ("find something interesting to listen to")
		if (P_RECOMMEND.matcher(input).matches()) {
			Map<String, String> slots = new HashMap<>(2);
			detectKind(input, slots);
			return res(NluResult.Intent.RECOMMEND, original, slots);
		}

		// Memory
		if (P_MEMORY_CLEAR.matcher(input).matches())
			return res(NluResult.Intent.MEMORY_MANAGE, original,
					Map.of(NluResult.SLOT_MEMORY_ACTION, "clear"));
		if (P_MEMORY_SHOW.matcher(input).matches())
			return res(NluResult.Intent.MEMORY_MANAGE, original,
					Map.of(NluResult.SLOT_MEMORY_ACTION, "show"));
		Matcher fm = P_FORGET.matcher(input);
		if (fm.matches())
			return res(NluResult.Intent.MEMORY_MANAGE, original,
					Map.of(NluResult.SLOT_MEMORY_ACTION, "forget",
							NluResult.SLOT_SUBJECT, fm.group("subject").trim()));

		// Sections ("open playlists", "show tv channels") - before the media actions, because
		// "open" is both a section and a search verb
		Matcher wm = P_OPEN_WEB.matcher(input);
		if (wm.matches()) {
			String web = wm.group("section").endsWith("browser") ? "web" : "youtube";
			return res(NluResult.Intent.OPEN_SECTION, original, Map.of(NluResult.SLOT_SECTION, web));
		}
		Matcher om = P_OPEN_SECTION.matcher(input);
		if (om.matches()) {
			Map<String, String> slots = new HashMap<>(2);
			slots.put(NluResult.SLOT_SECTION, normalizeSection(om.group("section")));
			return res(NluResult.Intent.OPEN_SECTION, original, slots);
		}

		// Media actions with a query
		Matcher m = P_MEDIA_ACTION.matcher(input);
		if (m.matches()) {
			String rest = m.group("rest");
			Matcher om2 = P_MEDIA_ACTION_OPT.matcher(rest);
			if (om2.matches()) rest = om2.group("rest");
			rest = rest.trim();

			Map<String, String> slots = new HashMap<>(4);
			String kind = detectKind(rest, slots);
			String stripped = stripKind(rest, kind).trim();

			// "play the next episode" / "play the previous one"
			if (P_NEXT.matcher("play " + stripped).matches())
				return res(NluResult.Intent.NEXT, original, null);
			if (P_PREV.matcher("play " + stripped).matches())
				return res(NluResult.Intent.PREVIOUS, original, null);

			// "play my favorite music" / "show me my favorite iptv channels"
			if (stripped.matches("(?:my |the )?(?:favorite|favourite).*") ||
					stripped.matches("favorites?")) {
				slots.put(NluResult.SLOT_FAV_ACTION,
						input.startsWith("play") || input.startsWith("listen") ? "play" : "show");
				return res(NluResult.Intent.FAVORITES, original, slots);
			}

			// "play something relaxing" / "find something to listen to"
			if (stripped.matches("(?:something|anything).*")) {
				slots.put(NluResult.SLOT_SUBJECT,
						stripped.replaceFirst("^(?:something|anything) ?(?:interesting|good|new)? ?(?:to (?:listen to|watch))?", "").trim());
				return res(NluResult.Intent.RECOMMEND, original, slots);
			}

			if (!stripped.isEmpty()) {
				slots.put(NluResult.SLOT_QUERY, stripped);
				if ("news".equals(kind) || "channel".equals(kind)) slots.put(NluResult.SLOT_KIND, kind);
				return res(NluResult.Intent.PLAY, original, slots);
			}
			if (kind != null) {
				// e.g. "find a podcast": the kind alone is the whole request
				slots.put(NluResult.SLOT_QUERY, kind);
				slots.put(NluResult.SLOT_KIND, kind);
				return res(NluResult.Intent.PLAY, original, slots);
			}
			// bare "play" / "listen" - continue the playback
			return res(NluResult.Intent.RESUME, original, null);
		}

		// Seek / speed / volume / equalizer
		if ((m = P_SEEK.matcher(input)).matches()) {
			int sec = toNumber(m.group("num"));
			if (sec > 0) {
				sec *= unitSeconds(m.group("unit"));
				Map<String, String> slots = new HashMap<>(2);
				slots.put(NluResult.SLOT_SECONDS, String.valueOf(m.group("ff") != null ? sec : -sec));
				return res(NluResult.Intent.SEEK, original, slots);
			}
		}
		if ((m = P_SEEK_TO.matcher(input)).matches()) {
			int sec = toNumber(m.group("num"));
			if (sec >= 0) {
				Map<String, String> slots = new HashMap<>(2);
				slots.put(NluResult.SLOT_SECONDS, String.valueOf((long) sec * unitSeconds(m.group("unit"))));
				return res(NluResult.Intent.SEEK_TO, original, slots);
			}
		}
		if ((m = P_SPEED.matcher(input)).matches()) {
			float speed = toSpeed(m.group("num"));
			if (speed > 0) {
				Map<String, String> slots = new HashMap<>(2);
				slots.put(NluResult.SLOT_SPEED, String.valueOf(speed));
				return res(NluResult.Intent.SPEED, original, slots);
			}
		}
		if ((m = P_VOLUME_SET.matcher(input)).matches()) {
			int v = toNumber(m.group("num"));
			if (v >= 0) {
				Map<String, String> slots = new HashMap<>(2);
				slots.put(NluResult.SLOT_VOLUME, "abs:" + v);
				return res(NluResult.Intent.VOLUME, original, slots);
			}
		}
		if (P_VOLUME_UP.matcher(input).find() || P_VOLUME_DOWN.matcher(input).find()) {
			boolean up = P_VOLUME_UP.matcher(input).find();
			int delta = 10;
			Matcher by = P_VOLUME_BY.matcher(input);
			if (by.find()) {
				int n = toNumber(by.group("num"));
				if (n > 0) delta = n;
			}
			Map<String, String> slots = new HashMap<>(2);
			slots.put(NluResult.SLOT_VOLUME, String.valueOf(up ? delta : -delta));
			return res(NluResult.Intent.VOLUME, original, slots);
		}
		Matcher em = P_EQ_TARGET.matcher(input);
		if (em.find()) {
			String target = normalizeEq(em.group(1));
			Map<String, String> slots = new HashMap<>(4);
			slots.put(NluResult.SLOT_EQ_TARGET, target);
			if (P_EQ_UP.matcher(input).find()) slots.put(NluResult.SLOT_EQ_DELTA, "1");
			else if (P_EQ_DOWN.matcher(input).find()) slots.put(NluResult.SLOT_EQ_DELTA, "-1");
			else slots.put(NluResult.SLOT_EQ_DELTA, "0");
			return res(NluResult.Intent.EQUALIZER, original, slots);
		}

		if (P_IPTV_ON.matcher(input).matches())
			return res(NluResult.Intent.IPTV_PROGRAMS, original, null);
		if (P_HISTORY.matcher(input).matches()) return res(NluResult.Intent.HISTORY, original, null);
		if (P_HELP.matcher(input).matches()) return res(NluResult.Intent.HELP, original, null);

		return new NluResult(NluResult.Intent.UNKNOWN, java.util.Collections.emptyMap(), 0f, original, true);
	}

	@NonNull
	private static NluResult res(NluResult.Intent intent, String utterance, @Nullable Map<String, String> slots) {
		return new NluResult(intent, slots, 0.9f, utterance, true);
	}

	/**
	 * Lower case, without punctuation, with single spaces. Decimal numbers ("1.5") survive:
	 * the dot between digits is kept.
	 */
	@NonNull
	static String clean(String s) {
		if (s == null) return "";
		String c = s.toLowerCase(Locale.ROOT);
		c = c.replaceAll("(\\d)\\.(\\d)", "$1DOTDOT$2");
		c = c.replaceAll("^(?:(?:ok|okay|hey|please)[ ,]+)+", "");
		c = c.replaceAll("[\\p{Punct}]+", " ").replaceAll("\\s+", " ").trim();
		c = c.replace("dotdot", ".").replace("DOTDOT", ".");
		return c.replaceAll("\\s+", " ").trim();
	}

	private static String detectKind(String s, Map<String, String> slots) {
		if (s.contains("podcast")) slots.put(NluResult.SLOT_KIND, "podcast");
		else if (s.contains("music") || s.contains("song")) slots.put(NluResult.SLOT_KIND, "music");
		else if (s.contains("video") || s.contains("movie")) slots.put(NluResult.SLOT_KIND, "video");
		else if (s.contains("radio")) slots.put(NluResult.SLOT_KIND, "radio");
		else if (s.contains("audiobook")) slots.put(NluResult.SLOT_KIND, "audiobook");
		else if (s.contains("news")) slots.put(NluResult.SLOT_KIND, "news");
		else if (s.contains("channel")) slots.put(NluResult.SLOT_KIND, "channel");
		else if (s.contains("episode")) slots.put(NluResult.SLOT_KIND, "episode");
		else if (s.contains("iptv") || s.contains(" tv")) slots.put(NluResult.SLOT_KIND, "channel");
		return slots.get(NluResult.SLOT_KIND);
	}

	private static String stripKind(String s, @Nullable String kind) {
		if (kind == null) return s;
		return s.replaceAll("(?:podcasts?|music|songs?|videos?|movies?|radio|audiobooks?|channels?|news|episodes?)", " ")
				.replaceAll("\\s+", " ").trim();
	}

	private static String normalizeSection(String section) {
		if (section.startsWith("folder")) return "folders";
		if (section.startsWith("favorite") || section.startsWith("favourite")) return "favorites";
		if (section.startsWith("playlist")) return "playlists";
		if (section.startsWith("tv") || section.equals("iptv")) return "tv";
		if (section.startsWith("history")) return "history";
		if (section.startsWith("settings")) return "settings";
		if (section.startsWith("equalizer")) return "equalizer";
		return "assistant";
	}

	private static String normalizeEq(String target) {
		if (target.startsWith("bass")) return "bass";
		if (target.startsWith("treble")) return "treble";
		if (target.startsWith("virtual")) return "virtualizer";
		return "equalizer";
	}

	private static int unitSeconds(@Nullable String unit) {
		if (unit == null) return 1; // plain number means seconds
		char c = unit.charAt(0);
		if ((c == 'm') && !unit.startsWith("mo")) return 60;
		if (c == 'h') return 3600;
		return 1;
	}

	private static float toSpeed(String s) {
		try {
			float f = Float.parseFloat(s.replace(',', '.'));
			return ((f > 0.05f) && (f <= 16f)) ? f : -1;
		} catch (NumberFormatException e) {
			int i = toNumber(s);
			return (i > 0) ? i : -1;
		}
	}

	/** Parses a number word or a digit string; "a bit"/"some" mean 10; -1 when unknown. */
	static int toNumber(@Nullable String s) {
		if (s == null) return -1;
		s = s.trim().toLowerCase(Locale.ROOT);
		if (s.isEmpty()) return -1;
		if (s.matches("\\d+")) {
			try {
				return Integer.parseInt(s);
			} catch (NumberFormatException ignore) {
			}
		}
		if (s.equals("a bit") || s.equals("some") || s.equals("a little") || s.equals("few")) return 10;
		// "twenty five" style compounds
		String[] parts = s.split("[\\s-]+");
		int total = -1;
		for (String p : parts) {
			int v = wordValue(p);
			if (v < 0) return -1;
			total = (total < 0) ? v : total + v;
		}
		return total;
	}

	private static int wordValue(String w) {
		for (int i = 0; i < NUMBER_WORDS.length; i++) {
			if (NUMBER_WORDS[i].equals(w)) {
				return (i >= 20) ? (i - 18) * 10 : i;
			}
		}
		if (w.equals("quarter")) return 15;
		if (w.equals("half")) return 30;
		return -1;
	}

	/** Ordinal words "first"..."tenth" → 1..10, or -1. */
	static int ordinalWord(String input) {
		Matcher m = P_ORDINAL_WORD.matcher(input);
		if (!m.find()) return -1;
		return switch (m.group(1)) {
			case "first" -> 1;
			case "second" -> 2;
			case "third" -> 3;
			case "fourth" -> 4;
			case "fifth" -> 5;
			case "sixth" -> 6;
			case "seventh" -> 7;
			case "eighth" -> 8;
			case "ninth" -> 9;
			default -> 10;
		};
	}

	@NonNull
	@Override
	public String getName() {
		return "Offline rules";
	}

	static {
		Log.d("RuleBasedNlu ready");
	}
}
