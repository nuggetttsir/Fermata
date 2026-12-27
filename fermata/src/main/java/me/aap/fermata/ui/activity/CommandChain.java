package me.aap.fermata.ui.activity;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits "search cats and then click the first video that's there" into separate commands and drops
 * the extra words after a pick. Plain Java, so that it can be tested without Android.
 */
public final class CommandChain {
	private static final String PICK_VERB = "(?:click|tap|press|select|choose|play|watch|open)(?: on)?";
	private static final String INDEX = "(?:first|second|third|fourth|fifth|sixth|seventh|eighth|" +
			"ninth|tenth|last|top|\\d{1,2}(?:st|nd|rd|th))";
	private static final String PICK = PICK_VERB + " (?:the )?" + INDEX +
			"(?: (?:video|result|one|link|item|option))?";
	private static final String TAIL = "(?: (?:that(?:'s| is)? )?(?:there|here|shown|listed|" +
			"(?:comes?|shows?|pops?) up|appears?|you (?:see|find)|(?:on|in) (?:the )?" +
			"(?:screen|page|list|results)))*";
	/** "and then" may precede any command; a bare "and" only a pick, to keep "cats and dogs". */
	private static final Pattern CONNECTOR = Pattern.compile(
			"[,.;]?\\s+(?:(?:and then|and after that|after that|then)\\s+(?=(?:please )?(?:" + PICK +
					"|(?:pause|resume|scroll|search|skip|mute|unmute|full ?screen|go back)\\b))" +
					"|and\\s+(?=(?:please )?" + PICK + TAIL + "$))",
			Pattern.CASE_INSENSITIVE);
	private static final Pattern PICK_ONLY = Pattern.compile(
			"^(?:please )?(" + PICK + ")" + TAIL + "[.!?]*$", Pattern.CASE_INSENSITIVE);

	private CommandChain() {
	}

	public static List<String> split(String said) {
		List<String> out = new ArrayList<>();
		for (String part : CONNECTOR.split(said.trim().replace('’', '\''))) {
			Matcher m = PICK_ONLY.matcher(part);
			out.add(m.matches() ? m.group(1) : part.trim());
		}
		return out;
	}

	/** True if the command picks a result, so the results have to be on the page first. */
	public static boolean isPick(String command) {
		return PICK_ONLY.matcher(command).matches();
	}
}
