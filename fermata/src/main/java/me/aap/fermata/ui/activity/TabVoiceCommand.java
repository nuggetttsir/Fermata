package me.aap.fermata.ui.activity;

import androidx.annotation.Nullable;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import me.aap.fermata.R;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.ui.fragment.MainActivityFragment;
import me.aap.utils.app.App;
import me.aap.utils.log.Log;

/**
 * Voice commands that switch the tab (section) of the app:
 * <ul>
 *   <li>"YouTube tab"</li>
 *   <li>"Browser tab", "Internet tab", "Web tab"</li>
 * </ul>
 * Anything said after the tab name is handed over to the new tab, so that
 * "go to the YouTube tab and search for cats" or "go to the internet tab and go to cnn.com" work.
 */
public final class TabVoiceCommand {
	private static final String GO = "(?:(?:please )?(?:go|switch|jump|navigate|change) (?:over )?to |open |show |take me to |bring up )";
	private static final String NAME = "(you ?tube|web browser|browser|internet|web)";

	/** "[go to] [the] youtube tab [and] <rest>" */
	private static final Pattern TAB = Pattern.compile(
			"^" + GO + "?(?:the )?" + NAME + "(?: tab| section| screen)" +
					"(?:(?:,? (?:and then|and|then)|,)? (.+))?$");
	/** "go to youtube", "open the browser" */
	private static final Pattern TAB_BARE = Pattern.compile("^" + GO + "(?:the )?" + NAME + "$");

	public static final class Result {
		public final int fragmentId;
		@Nullable
		public final String rest;

		Result(int fragmentId, @Nullable String rest) {
			this.fragmentId = fragmentId;
			this.rest = rest;
		}
	}

	private TabVoiceCommand() {
	}

	/** Lower case, without the leading "ok", "hey", "please" and the trailing punctuation. */
	private static String clean(String s) {
		if (s == null) return "";
		String t = s.toLowerCase(Locale.ROOT).trim().replaceAll("[.!?,]+$", "").trim();
		t = t.replaceAll("^(?:(?:ok|okay|hey|please)[ ,]+)+", "").trim();
		return t.replaceAll("\\s+", " ");
	}

	/** @return null if it's not a tab command */
	@Nullable
	public static Result parse(String spoken) {
		String t = clean(spoken);
		if (t.isEmpty()) return null;

		Matcher m = TAB.matcher(t);
		String name;
		String rest = null;

		if (m.matches()) {
			name = m.group(1);
			rest = m.group(2);
		} else if ((m = TAB_BARE.matcher(t)).matches()) {
			name = m.group(1);
		} else {
			return null;
		}

		int id = name.replace(" ", "").equals("youtube") ? R.id.youtube_fragment : R.id.web_browser_fragment;
		return new Result(id, ((rest == null) || rest.isBlank()) ? null : rest.trim());
	}

	/**
	 * Switches the tab, if it's a tab command.
	 *
	 * @return false if it's not a tab command (or the tab isn't available)
	 */
	public static boolean run(MainActivityDelegate a, String spoken) {
		Result r = parse(spoken);
		if (r == null) return false;
		if (!AddonManager.get().hasAddon(r.fragmentId)) return false;

		a.showFragment(r.fragmentId);
		if (r.rest != null) deliver(a, r.fragmentId, r.rest, 0);
		return true;
	}

	/** Waits until the tab is shown and ready, then gives it the rest of the sentence. */
	private static void deliver(MainActivityDelegate a, int id, String rest, int attempt) {
		if (attempt >= 80) {
			Log.e("Failed to deliver the voice command to the fragment ", id);
			return;
		}

		MainActivityFragment f = a.getActiveMainActivityFragment();
		if ((f != null) && (f.getFragmentId() == id) && f.runVoiceText(rest)) return;
		App.get().getHandler().postDelayed(() -> deliver(a, id, rest, attempt + 1), 100);
	}
}
