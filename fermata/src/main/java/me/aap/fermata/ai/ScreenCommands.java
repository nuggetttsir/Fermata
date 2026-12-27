package me.aap.fermata.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits a request into several commands and recognizes those that control the screen.
 * Plain Java, so that it can be tested without Android.
 *
 * @author Fermata AI assistant
 */
final class ScreenCommands {
	/** Words that may start a command: "and" splits a request only in front of one of them. */
	private static final String VERB = "(?:go|open|show|switch|navigate|take me|bring up|jump|" +
			"change to|play|pause|resume|stop|search|look up|find|scroll|swipe|click|tap|press|select|" +
			"choose|watch|next|previous|skip|rewind|fast forward|turn|volume|mute|unmute|full ?screen|" +
			"exit|close|hide|back|read|refresh|reload|add|set|increase|decrease|raise|lower)\\b";
	private static final Pattern CONNECTOR = Pattern.compile("(?:\\s*[,;]\\s*|\\s+)" +
			"(?:(?:and then|and also|and after that|after that|then|and|also)\\s+|(?<=[,;]\\s?))" +
			"(?=(?:please |also )?(?:in the search (?:bar|box),? )?" + VERB + ")",
			Pattern.CASE_INSENSITIVE);
	private static final Pattern FILLERS = Pattern.compile("^(?:(?:ok|okay|hey|please|also|" +
			"can you|could you|will you|would you|i want you to|i want to|i'd like to|" +
			"in the search (?:bar|box))[ ,]+)+");
	private static final Pattern GO = Pattern.compile("^(?:(?:go|switch|jump|navigate|change)" +
			"(?: over)? to |go on |open |show (?:me )?|take me to |bring up )?(?:the |my )?" +
			"(you ?tube|web browser|browser|internet|web|folders?|files|favou?rites?|playlists?|" +
			"live tv|television|tv(?: channels)?|settings|equalizer|(?:ai )?assistant)" +
			"( tab| section| screen| page)?$");
	private static final Pattern GRID = Pattern.compile(
			"^(?:(?:show|open)(?: me)?(?: the)? )?(grid|numbers|tags)$");
	private static final Pattern SCROLL = Pattern.compile(
			"^(?:scroll|swipe|page|move)(?: the (?:screen|page|list))? (up|down|left|right)" +
					"(?: a (?:bit|little)| some| more)?$");
	private static final Pattern BACK = Pattern.compile("^(?:go )?back(?: a screen)?$");
	private static final Pattern MENU = Pattern.compile("^(?:open|show)(?: me)?(?: the)? menu$");
	/** Commands that the web pages (YouTube, the browser) understand by themselves. */
	private static final Pattern WEB = Pattern.compile("^(?:search|google|look up|click|tap|press|" +
			"select|choose|watch|play|pause|resume|stop|next|previous|skip|rewind|fast forward|" +
			"scroll|page|full ?screen|exit full ?screen|refresh|reload|read|go back|back|" +
			"show (?:the )?numbers|hide (?:the )?numbers|open (?:the )?(?:first|second|third|fourth|" +
			"fifth|\\d+(?:st|nd|rd|th)?)\\b)\\b.*");
	private static final Pattern ON_WEB = Pattern.compile(
			"^(search(?: for)?|look up|find|play|watch) (.+) (?:on|in) (?:the )?(you ?tube|browser)$");
	private static final Pattern SEARCH_WEB = Pattern.compile(
			"^(?:search|look on) (?:the )?(you ?tube|browser) for (.+)$");
	private static final Pattern TYPE = Pattern.compile(
			"^(?:type|enter|put) (.+) (?:in|into) the search (?:bar|box)$");
	private static final Pattern END = Pattern.compile(
			"^(?:stop listening|never ?mind|cancel|that's all|that is all|goodbye|bye)$");

	private ScreenCommands() {
	}

	/** Lower case, without the polite words and the punctuation around the command. */
	static String clean(String s) {
		String t = s.toLowerCase(Locale.ROOT).replace('’', '\'').trim().replaceAll("\\s+", " ");
		t = t.replaceAll("[.!?,;]+$", "").trim();
		t = FILLERS.matcher(t).replaceFirst("");
		return t.replaceAll("[ ,]+please$", "").trim();
	}

	/** The commands of the request, in the order in which they are to run. */
	static List<String> split(String request) {
		List<String> out = new ArrayList<>();
		for (String part : CONNECTOR.split(request.trim())) {
			String c = clean(part);
			if (c.isEmpty()) continue;
			Matcher m;
			if ((m = ON_WEB.matcher(c)).matches()) {
				addWeb(out, m.group(3), m.group(2), m.group(1).equals("play") || m.group(1).equals("watch"));
			} else if ((m = SEARCH_WEB.matcher(c)).matches()) {
				addWeb(out, m.group(1), m.group(2), false);
			} else if ((m = TYPE.matcher(c)).matches()) {
				out.add("search for " + m.group(1));
			} else {
				out.add(part.trim());
			}
		}
		return out;
	}

	private static void addWeb(List<String> out, String tab, String query, boolean play) {
		out.add("open " + (tab.endsWith("browser") ? "browser" : "youtube"));
		out.add("search for " + query);
		if (play) out.add("play the first video");
	}

	/** The section asked for, as {@code showSection()} takes it, or null if it's not such a command. */
	static String section(String command) {
		String c = clean(command);
		Matcher m = GO.matcher(c);
		if (!m.matches()) return null;
		// A bare word ("settings") is not a command, "youtube tab" is
		if ((m.start(1) == 0) && (m.group(2) == null)) return null;
		String n = m.group(1).replace(" ", "");
		if (n.equals("youtube")) return "youtube";
		if (n.endsWith("browser") || n.equals("internet") || n.equals("web")) return "web";
		if (n.startsWith("folder") || n.equals("files")) return "folders";
		if (n.startsWith("favo")) return "favorites";
		if (n.startsWith("playlist")) return "playlists";
		if (n.startsWith("tv") || n.equals("livetv") || n.equals("television")) return "tv";
		return n.endsWith("assistant") ? "assistant" : n;
	}

	/** "grid" or "numbers" - what the numbered grid of the app is to show, or null. */
	static String grid(String command) {
		Matcher m = GRID.matcher(clean(command));
		if (!m.matches()) return null;
		return m.group(1).equals("grid") ? "grid" : "numbers";
	}

	/** up, down, left or right, or null. */
	static String scroll(String command) {
		Matcher m = SCROLL.matcher(clean(command));
		return m.matches() ? m.group(1) : null;
	}

	static boolean isBack(String command) {
		return BACK.matcher(clean(command)).matches();
	}

	static boolean isMenu(String command) {
		return MENU.matcher(clean(command)).matches();
	}

	static boolean isWebCommand(String command) {
		String c = clean(command);
		// The favorites and the playlists belong to the app, not to the page
		return WEB.matcher(c).matches() && !c.matches(".*\\b(?:my )?(?:favou?rites?|playlists?)\\b.*");
	}

	static boolean isEndOfTalk(String command) {
		return END.matcher(clean(command)).matches();
	}
}
