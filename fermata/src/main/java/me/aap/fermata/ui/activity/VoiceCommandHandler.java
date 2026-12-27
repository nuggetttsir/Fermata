package me.aap.fermata.ui.activity;

import static me.aap.fermata.media.pref.PlaybackControlPrefs.TIME_UNIT_SECOND;
import static me.aap.fermata.ui.activity.MainActivityPrefs.VOICE_CONTROL_SUBST;
import static me.aap.fermata.ui.activity.VoiceCommand.ACTION_CHAT;
import static me.aap.utils.ui.UiUtils.ID_NULL;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;

import androidx.annotation.IdRes;
import androidx.annotation.StringRes;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import me.aap.fermata.R;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.engine.MediaEngineManager;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.ui.fragment.FavoritesFragment;
import me.aap.fermata.ui.fragment.MainActivityFragment;
import me.aap.fermata.ui.fragment.MediaLibFragment;
import me.aap.utils.app.App;
import me.aap.utils.log.Log;
import me.aap.utils.text.PatternCompat;
import me.aap.utils.text.SharedTextBuilder;

/**
 * @author Andrey Pavlenko
 */
class VoiceCommandHandler {
	/** "stop listening", as the numbered grid understands it: taken in every voice control language. */
	private static final Pattern STOP_LISTENING = Pattern.compile("stop listening");
	/** The punctuation that the recognizer adds to what was said, and the commands don't take. */
	private static final Pattern TRAILING_PUNCT = Pattern.compile("[.!?,;:]+$");
	/** The filler words to strip, so that "hey", "hey, play" or "ok pause" are heard as "play", "pause". */
	private static final Pattern FILLERS = Pattern.compile("^(?:(?:ok|okay|hey|please)[ ,]+)+");
	/**
	 * "play the video", "play it", "resume", "continue", "unpause" and the like: the playback that
	 * has been paused is to go on - not the title of something to search for. Like the commands of
	 * the web pages (see WebVoice), taken in English in every language.
	 */
	private static final Pattern RESUME = Pattern.compile(
			"^(?:play|resume|continue|unpause|start)(?: (?:the|this|it))?(?: video| playback| music| song| track)?" +
					"(?: again| now)?$");
	private static final String ACTION = "A";
	private static final String LOCATION = "L";
	private static final String QUERY = "Q";
	private static final String NUMBER = "N";
	private static final String UNIT = "U";
	private final MainActivityDelegate activity;
	private String lang;
	private Pattern aFind;
	private Pattern aOpen;
	private Pattern aPause;
	private Pattern aStop;
	private Pattern aStopListening;
	private Pattern aPlay;
	private Pattern aPlayFavorites;
	private Pattern aSubOn;
	private Pattern aSubOff;
	private Pattern aSubChange;
	private Pattern aAudioChange;
	private Pattern lFolders;
	private Pattern lFavorites;
	private Pattern lPlaylists;
	private Pattern lTV;
	private Pattern lYoutube;
	private Pattern lBrowser;
	private Pattern uMinute;
	private Pattern uHour;
	private Pattern cCurTrack;
	private PatternCompat cFF;
	private PatternCompat cRW;
	private PatternCompat cFindPlayOpen;
	private PatternCompat cChat;
	private String[] nums;
	private Map<String, String> subst = Collections.emptyMap();

	VoiceCommandHandler(MainActivityDelegate activity) {
		this.activity = activity;
	}

	private void init() {
		String lang = activity.getPrefs().getVoiceControlLang(activity);
		if (lang.equals(this.lang)) return;

		Context ctx = activity.getContext();
		Configuration cfg = new Configuration(ctx.getResources().getConfiguration());
		cfg.setLocale(Locale.forLanguageTag(lang));
		Resources res = ctx.createConfigurationContext(cfg).getResources();
		aFind = compile(res, R.string.vcmd_action_find);
		aOpen = compile(res, R.string.vcmd_action_open);
		aPause = compile(res, R.string.vcmd_action_pause);
		aStop = compile(res, R.string.vcmd_action_stop);
		aStopListening = compile(res, R.string.vcmd_stop_listening);
		aPlay = compile(res, R.string.vcmd_action_play);
		aPlayFavorites = compile(res, R.string.vcmd_action_play_favorites);
		aSubOn = compile(res, R.string.vcmd_action_sub_on);
		aSubOff = compile(res, R.string.vcmd_action_sub_off);
		aSubChange = compile(res, R.string.vcmd_action_sub_change);
		aAudioChange = compile(res, R.string.vcmd_action_audio_change);
		lFolders = compile(res, R.string.vcmd_location_folders);
		lFavorites = compile(res, R.string.vcmd_location_favorites);
		lPlaylists = compile(res, R.string.vcmd_location_playlists);
		lTV = compile(res, R.string.vcmd_location_tv);
		lYoutube = compile(res, R.string.vcmd_location_youtube);
		lBrowser = compile(res, R.string.vcmd_location_browser);
		uMinute = compile(res, R.string.vcmd_time_unit_minute);
		uHour = compile(res, R.string.vcmd_time_unit_hour);
		cCurTrack = compile(res, R.string.vcmd_cur_track);
		cFF = PatternCompat.compile(res.getString(R.string.vcmd_ff));
		cRW = PatternCompat.compile(res.getString(R.string.vcmd_rw));
		cFindPlayOpen = PatternCompat.compile(res.getString(R.string.vcmd_find_play_open));
		cChat = PatternCompat.compile(res.getString(R.string.vcmd_chat));
		nums = res.getString(R.string.vcmd_nums).split(" ");
		updateWordSubst();
		this.lang = lang;
	}

	public boolean handle(List<String> cmd) {
		return !cmd.isEmpty() && handle(cmd.get(0));
	}

	public boolean handle(String cmd) {
		return handle(cmd, true);
	}

	/**
	 * @param titleSearch false to not take what was said for the title of something to play, since the
	 *                     microphone may be hearing the playback; what is said with "play", "find" or
	 *                     "open" is taken anyway
	 */
	public boolean handle(String cmd, boolean titleSearch) {
		init();
		cmd = clean(subst(cmd));
		// Only "hey", "ok", "please" and the like was said: noise, not a command
		if (cmd.isEmpty()) return true;

		List<String> parts = CommandChain.split(cmd);
		if (parts.size() > 1) return handleChain(parts, titleSearch);
		cmd = parts.get(0);

		// "YouTube tab", "Browser tab", "Internet tab" (+ whatever is said after them)
		if (TabVoiceCommand.run(activity, cmd)) return true;

		AddonManager amgr = AddonManager.get();

		if (amgr.hasAddon(R.id.chat_addon)) {
			Matcher m = cChat.matcher(cmd);
			if (m.matches() &&
					(activity.showFragment(R.id.chat_addon) instanceof MainActivityFragment f)) {
				f.voiceCommand(new VoiceCommand(cChat.group(m, QUERY), ACTION_CHAT));
				return true;
			}
		}

		if (aPlay.matcher(cmd).matches() || RESUME.matcher(cmd).matches()) {
			activity.getMediaSessionCallback().play().thenRun(activity::goToCurrent);
			return true;
		}
		if (aPause.matcher(cmd).matches()) {
			activity.getMediaSessionCallback().onPause();
			return true;
		}
		if (aStop.matcher(cmd).matches()) {
			activity.getMediaSessionCallback().onStop();
			return true;
		}
		if (aPlayFavorites.matcher(cmd).matches()) {
			activity.showFragment(R.id.favorites_fragment);
			playFavorites(0);
			return true;
		}
		if (cCurTrack.matcher(cmd).matches()) {
			activity.goToCurrent();
			return true;
		}

		MediaSessionCallback cb = activity.getMediaSessionCallback();
		MediaEngineManager mgr = cb.getEngineManager();
		MediaEngine eng;

		if (mgr.isVlcPlayerSupported() && ((eng = cb.getEngine()) != null)) {
			if (aSubOn.matcher(cmd).matches()) {
				if (eng.getCurrentSubtitleStreamInfo() != null) return true;
				eng.getSubtitleStreamInfo().main().onSuccess(sub -> {
					if (!sub.isEmpty()) eng.setCurrentSubtitleStream(sub.get(0));
				});
				return true;
			}
			if (aSubOff.matcher(cmd).matches()) {
				eng.setCurrentSubtitleStream(null);
				return true;
			}
			if (aSubChange.matcher(cmd).matches()) {
				eng.getSubtitleStreamInfo().main().onSuccess(sub -> {
					if (sub.isEmpty()) return;
					var cur = eng.getCurrentSubtitleStreamInfo();
					if (cur == null) eng.setCurrentSubtitleStream(sub.get(0));
					else eng.setCurrentSubtitleStream(next(sub, cur));
				});
				return true;
			}
			if (aAudioChange.matcher(cmd).matches()) {
				eng.setCurrentAudioStream(next(eng.getAudioStreamInfo(), eng.getCurrentAudioStreamInfo()));
				return true;
			}
		}

		Matcher m;
		PatternCompat ff = null;
		if ((m = cFF.matcher(cmd)).matches()) ff = cFF;
		else if ((m = cRW.matcher(cmd)).matches()) ff = cRW;

		if (ff != null) {
			String n = ff.group(m, NUMBER);
			if (n == null) return false;
			String u = ff.group(m, UNIT);
			int time = toNum(n);
			if (time < 0) return false;
			if (matches(uMinute, u)) time *= 60;
			else if (matches(uHour, u)) time *= 3600;
			return activity.getMediaSessionCallback()
					.rewindFastForward(ff == cFF, time, TIME_UNIT_SECOND, 1);
		}

		if ((m = cFindPlayOpen.matcher(cmd)).matches()) {
			String q = cFindPlayOpen.group(m, QUERY);
			if ((q == null) || (q.trim().isEmpty())) return false;
			int action = matches(aFind, cFindPlayOpen.group(m, ACTION)) ? VoiceCommand.ACTION_FIND :
					matches(aOpen, cFindPlayOpen.group(m, ACTION)) ? VoiceCommand.ACTION_OPEN :
							VoiceCommand.ACTION_PLAY;
			VoiceCommand vcmd = new VoiceCommand(q, action);
			String location = cFindPlayOpen.group(m, LOCATION);

			if (location == null) {
				MainActivityFragment f = activity.getActiveMainActivityFragment();
				if ((f == null) || !f.isVoiceCommandsSupported()) return false;
				// No title to play is asked for: what was heard may be the playback itself
				if (!titleSearch && (cFindPlayOpen.group(m, ACTION) == null)) return false;
				f.voiceCommand(vcmd);
				return true;
			}

			int fid = locationFragment(location, amgr);
			if (fid == ID_NULL) return false;
			activity.showFragment(fid);
			searchInFragment(fid, vcmd, 0);
			return true;
		}

		return false;
	}

	/** Several commands in one sentence, one after another. */
	private boolean handleChain(List<String> parts, boolean titleSearch) {
		// "cats and then click the first video": there's nothing to click before a search
		String first = parts.get(0);
		if (CommandChain.isPick(parts.get(1)) &&
				!first.matches("(?:search|find|play|watch|open|go|scroll|click|youtube|browser)\\b.*")) {
			parts.set(0, "search " + first);
		}
		// A web page runs the whole chain itself and waits for each command to take effect
		MainActivityFragment f = activity.getActiveMainActivityFragment();
		if (isWebPage(f) && f.runVoiceText(String.join(" and then ", parts))) return true;
		if (!handle(parts.get(0), titleSearch)) return false;
		List<String> rest = parts.subList(1, parts.size());
		App.get().getHandler().postDelayed(() -> runRest(rest, titleSearch, 0), 2000);
		return true;
	}

	private void runRest(List<String> rest, boolean titleSearch, int attempt) {
		MainActivityFragment f = activity.getActiveMainActivityFragment();
		String all = String.join(" and then ", rest);
		if (!isWebPage(f)) handle(all, titleSearch);
		else if (!f.runVoiceText(all) && (attempt < 50))
			App.get().getHandler().postDelayed(() -> runRest(rest, titleSearch, attempt + 1), 100);
	}

	private static boolean isWebPage(MainActivityFragment f) {
		if (f == null) return false;
		int id = f.getFragmentId();
		return (id == R.id.youtube_fragment) || (id == R.id.web_browser_fragment);
	}

	/**
	 * True if one of the recognized variants asks to stop listening. The phrase of the voice control
	 * language is taken, and English, the language of the numbered grid, is understood always.
	 */
	public boolean isStopListening(List<String> results) {
		if ((results == null) || results.isEmpty()) return false;
		for (String s : results) {
			if (isStopListening(s)) return true;
		}
		return false;
	}

	public boolean isStopListening(String spoken) {
		if (spoken == null) return false;
		init();
		// Lower case, without the punctuation and the leading "hey"/"ok", as the numbered grid takes it
		String c = clean(spoken);
		return STOP_LISTENING.matcher(c).matches() || aStopListening.matcher(c).matches();
	}

	/** True for "pause" and "stop": the playback isn't to be resumed after them. */
	public boolean isPauseOrStop(String cmd) {
		init();
		cmd = clean(subst(cmd));
		return matches(aPause, cmd) || matches(aStop, cmd);
	}

	/** True for "play", "play the video", "resume" and the like: the playback goes on, so the listening is over after it. */
	public boolean isPlay(String cmd) {
		init();
		cmd = clean(subst(cmd));
		return matches(aPlay, cmd) || RESUME.matcher(cmd).matches();
	}

	/**
	 * True if the voice control runs what was said right away, wherever it is: one of the global
	 * commands ("play favorites", "find YouTube cats", chat). The wake word ("hey") starts the voice
	 * control for them, the way it does for "play" and "pause".
	 */
	public boolean isGlobalVoiceCommand(String cmd) {
		return handleGlobal(cmd, false);
	}

	/**
	 * Lower case, without the trailing punctuation, the leading "hey"/"ok"/"please" and the excess
	 * spaces: what the recognizer returns and what the commands take.
	 */
	static String clean(String spoken) {
		if (spoken == null) return "";
		String c = spoken.toLowerCase(Locale.ROOT).trim().replaceAll("\\s+", " ");
		c = TRAILING_PUNCT.matcher(c).replaceAll("").trim();
		c = FILLERS.matcher(c).replaceAll("").trim();
		// the filler may have carried the punctuation: "hey, play." -> "hey, play" -> "play"
		return TRAILING_PUNCT.matcher(c).replaceAll("").trim();
	}

	/** @return the id of the fragment that the spoken location (folders, favorites, tv...) stands for */
	@IdRes
	private int locationFragment(String location, AddonManager amgr) {
		if (matches(lFolders, location)) return R.id.folders_fragment;
		if (matches(lFavorites, location)) return R.id.favorites_fragment;
		if (matches(lPlaylists, location)) return R.id.playlists_fragment;
		if (amgr.hasAddon(R.id.tv_fragment) && matches(lTV, location)) return R.id.tv_fragment;
		if (amgr.hasAddon(R.id.youtube_fragment) && matches(lYoutube, location))
			return R.id.youtube_fragment;
		if (amgr.hasAddon(R.id.web_browser_fragment) && matches(lBrowser, location))
			return R.id.web_browser_fragment;
		return ID_NULL;
	}

	/**
	 * The commands about the whole app that also make sense while the YouTube or the browser tab is
	 * shown, where "play", "pause", "skip" and so on belong to the web page instead:
	 * <ul>
	 *   <li>"play favorites"</li>
	 *   <li>"show current track"</li>
	 *   <li>"find / play / open [in] folders | favorites | playlists | TV | YouTube | browser &lt;query&gt;",
	 *       e.g. "play favorites jazz", "find YouTube cats"</li>
	 *   <li>"chat ..." (when the chat addon is installed)</li>
	 * </ul>
	 *
	 * @param run false only tells whether it is such a command, without doing anything
	 * @return false if it's not one of these commands
	 */
	boolean handleGlobal(String cmd, boolean run) {
		init();
		cmd = clean(subst(cmd));
		if (cmd.isEmpty()) return false;
		AddonManager amgr = AddonManager.get();
		Matcher m;

		if (amgr.hasAddon(R.id.chat_addon) && (m = cChat.matcher(cmd)).matches()) {
			if (run && (activity.showFragment(R.id.chat_addon) instanceof MainActivityFragment f)) {
				f.voiceCommand(new VoiceCommand(cChat.group(m, QUERY), ACTION_CHAT));
			}
			return true;
		}
		if (aPlayFavorites.matcher(cmd).matches()) {
			if (run) {
				activity.showFragment(R.id.favorites_fragment);
				playFavorites(0);
			}
			return true;
		}
		if (cCurTrack.matcher(cmd).matches()) {
			if (run) activity.goToCurrent();
			return true;
		}

		// Only with a location and an action said out loud, so that what is said to a web page
		// ("play tv shows" to YouTube) isn't taken away from it
		if (!(m = cFindPlayOpen.matcher(cmd)).matches()) return false;
		String location = cFindPlayOpen.group(m, LOCATION);
		String action = cFindPlayOpen.group(m, ACTION);
		String q = cFindPlayOpen.group(m, QUERY);
		if ((location == null) || (action == null) || (q == null) || q.trim().isEmpty()) return false;
		int fid = locationFragment(location, amgr);
		if (fid == ID_NULL) return false;

		if (run) {
			int a = matches(aFind, action) ? VoiceCommand.ACTION_FIND :
					matches(aOpen, action) ? VoiceCommand.ACTION_OPEN : VoiceCommand.ACTION_PLAY;
			activity.showFragment(fid);
			searchInFragment(fid, new VoiceCommand(q, a), 0);
		}
		return true;
	}

	private void searchInFragment(@IdRes int id, VoiceCommand cmd, int attempt) {
		if (attempt == 100) {
			Log.e("Failed to perform search in fragment ", id);
			return;
		}
		MainActivityFragment f = activity.getActiveMainActivityFragment();
		if ((f == null) || (f.getFragmentId() != id)) {
			activity.post(() -> searchInFragment(id, cmd, attempt + 1));
		} else if ((f.getFragmentId() == R.id.folders_fragment) ||
				(f.getFragmentId() == R.id.playlists_fragment)) {
			MediaLibFragment mf = (MediaLibFragment) f;
			mf.findFolder(cmd.getQuery()).onSuccess(folder -> {
				if (folder == null) {
					f.voiceCommand(cmd);
				} else {
					if (cmd.isPlay()) mf.playFolder(folder);
					else mf.openFolder(folder);
				}
			});
		} else {
			f.voiceCommand(cmd);
		}
	}

	private void playFavorites(int attempt) {
		if (attempt == 100) {
			Log.e("Failed to play favorites");
			return;
		}
		MainActivityFragment f = activity.getActiveMainActivityFragment();
		if (f instanceof FavoritesFragment) ((FavoritesFragment) f).play();
		else activity.post(() -> playFavorites(attempt + 1));
	}

	public void updateWordSubst() {
		String pref = activity.getPrefs().getStringPref(VOICE_CONTROL_SUBST);
		Map<String, String> subst = new HashMap<>();
		try (BufferedReader r = new BufferedReader(new StringReader(pref))) {
			for (String l = r.readLine(); l != null; l = r.readLine()) {
				int idx = l.indexOf(':');
				if (idx < 0) continue;
				subst.put(l.substring(0, idx).trim().toLowerCase(),
						l.substring(idx + 1).trim().toLowerCase());
			}
		} catch (IOException ignore) {
		}
		this.subst = subst.isEmpty() ? Collections.emptyMap() : subst;
	}

	private String subst(String cmd) {
		Map<String, String> subst = this.subst;
		int start = -1;

		try (SharedTextBuilder b = SharedTextBuilder.get()) {
			for (int i = 0, n = cmd.codePointCount(0, cmd.length()); i < n; i++) {
				int c = cmd.codePointAt(i);

				if (Character.isWhitespace(c)) {
					if (start == -1) continue;
					if (!subst.isEmpty()) {
						String r = subst.get(b.substring(start, b.length()));
						if (r != null) b.replace(start, b.length(), r);
					}
					start = -1;
				} else {
					if (start == -1) {
						if (b.length() != 0) b.append(' ');
						start = b.length();
					}
					b.appendCodePoint(Character.toLowerCase(c));
				}
			}
			if ((start != -1) && !subst.isEmpty()) {
				String r = subst.get(b.substring(start, b.length()));
				if (r != null) b.replace(start, b.length(), r);
			}

			return b.toString();
		}
	}

	private static boolean matches(Pattern p, String s) {
		return (s != null) && p.matcher(s).matches();
	}

	private static Pattern compile(Resources res, @StringRes int regex) {
		return Pattern.compile(res.getString(regex));
	}

	private int toNum(String n) {
		if (Character.isDigit(n.charAt(0))) {
			try {
				return Integer.parseInt(n);
			} catch (NumberFormatException ignore) {
			}
		}

		String v1 = n + '|';
		String v2 = '|' + n;
		for (int i = 0; i < nums.length; i++) {
			if (nums[i].equals(n) || nums[i].contains(v1) || nums[i].contains(v2)) return i;
		}
		return -1;
	}

	private static <T> T next(List<T> l, T t) {
		int idx = l.indexOf(t);
		return (idx < 0) ? t : l.get((++idx == l.size()) ? 0 : idx);
	}
}
