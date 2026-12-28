package me.aap.fermata.ai;

import static me.aap.fermata.ai.NluResult.Intent.*;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import me.aap.utils.async.FutureSupplier;

/**
 * The one list of everything the cloud AI may do. The system prompt is written from this list and
 * the answers are run by it, so a new feature only needs one new entry here.
 * <ul>
 *   <li>{@code page(...)} - a phrase that the YouTube / browser voice control understands</li>
 *   <li>{@code screen(...)} - a phrase that controls the screen of the app</li>
 *   <li>{@code media(...)} - a command of the app's player and library</li>
 *   <li>{@code add(...)} - anything else, with its own code</li>
 * </ul>
 * A {@code {}} stands for the value given by the AI.
 *
 * @author Fermata AI assistant
 */
final class AiActions {
	/** The pause after an action that loads something, before the next one is run. */
	static final long SLOW = 4000;
	static final long FAST = 900;

	/** What the actions are run with. */
	interface Host {
		/** True if YouTube or the browser is shown. */
		boolean onPage();

		FutureSupplier<String> media(@NonNull NluResult.Intent intent, @NonNull Map<String, String> slots);

		FutureSupplier<String> screen(@NonNull String command);

		FutureSupplier<String> page(@NonNull String command);

		/** Changes the settings or the layout, see {@link Customizer}. */
		default FutureSupplier<String> customize(@NonNull String action, @NonNull String value,
																						 @NonNull String kind) {
			return null;
		}
	}

	static final class Action {
		final String name;
		final String description;
		final long settle;
		private final BiFunction<Host, NluResult.Step, FutureSupplier<String>> code;

		private Action(String name, String description, long settle,
									 BiFunction<Host, NluResult.Step, FutureSupplier<String>> code) {
			this.name = name;
			this.description = description;
			this.settle = settle;
			this.code = code;
		}

		/** Returns null if the value needed by the action is missing. */
		@Nullable
		FutureSupplier<String> run(@NonNull Host host, @NonNull NluResult.Step step) {
			return code.apply(host, step);
		}
	}

	private static final Map<String, Action> ALL = new LinkedHashMap<>();

	static {
		// Playback: on YouTube and in the browser it's the video of the page that is controlled
		playback("pause", "pause", PAUSE, "pause");
		playback("resume", "continue the paused playback", RESUME, "play");
		playback("stop", "stop playback", STOP, "pause");
		playback("next", "next video or track", NEXT, "next video");
		playback("previous", "previous video or track", PREVIOUS, "previous video");
		add("seek", "skip by value seconds, negative goes back", FAST, (h, s) -> {
			Integer sec = number(s.value);
			if ((sec == null) || (sec == 0)) return null;
			return h.onPage() ? h.page((sec > 0 ? "skip " : "rewind ") + Math.abs(sec) + " seconds") :
					h.media(SEEK, slot(NluResult.SLOT_SECONDS, String.valueOf(sec)));
		});
		add("go_to_time", "jump to the position, value in seconds from the start", FAST, (h, s) -> {
			Integer sec = number(s.value);
			if ((sec == null) || (sec < 0)) return null;
			return h.onPage() ? h.page("go to " + sec + " seconds") :
					h.media(SEEK_TO, slot(NluResult.SLOT_SECONDS, String.valueOf(sec)));
		});
		add("speed", "playback speed, value 0.25 to 4", FAST, (h, s) -> s.value.isEmpty() ? null :
				h.onPage() ? h.page("speed " + s.value) :
						h.media(SPEED, slot(NluResult.SLOT_SPEED, s.value)));
		add("volume_up", "louder", FAST, (h, s) -> h.onPage() ? h.page("volume up") :
				h.media(VOLUME, slot(NluResult.SLOT_VOLUME, "10")));
		add("volume_down", "quieter", FAST, (h, s) -> h.onPage() ? h.page("volume down") :
				h.media(VOLUME, slot(NluResult.SLOT_VOLUME, "-10")));
		media("set_volume", "volume level, value 0 to 100", VOLUME, FAST, NluResult.SLOT_VOLUME, "abs:{}");

		// The app's player and library
		add("play", "play from the app's library; value: what to play, may be empty", SLOW, (h, s) -> {
			Map<String, String> slots = new LinkedHashMap<>();
			if (!s.value.isEmpty()) slots.put(NluResult.SLOT_QUERY, s.value);
			if (!s.kind.isEmpty()) slots.put(NluResult.SLOT_KIND, s.kind);
			return h.media(PLAY, slots);
		});
		media("search_library", "search the app's library without playing", SEARCH, SLOW,
				NluResult.SLOT_QUERY, "{}");
		media("resume_last", "resume what was played last time", RESUME_LAST, SLOW);
		add("recommend", "suggest something from the library; value: subject, may be empty", FAST,
				(h, s) -> {
					Map<String, String> slots = new LinkedHashMap<>();
					if (!s.value.isEmpty()) slots.put(NluResult.SLOT_SUBJECT, s.value);
					if (!s.kind.isEmpty()) slots.put(NluResult.SLOT_KIND, s.kind);
					return h.media(RECOMMEND, slots);
				});
		add("tv", "TV channels; value: channel name, may be empty", SLOW, (h, s) -> h.media(IPTV_PROGRAMS,
				s.value.isEmpty() ? Collections.emptyMap() : slot(NluResult.SLOT_QUERY, s.value)));
		media("play_favorites", "play the favorites", FAVORITES, SLOW, NluResult.SLOT_FAV_ACTION, "play");
		media("add_favorite", "add what is playing in the app to favorites", FAVORITES, FAST,
				NluResult.SLOT_FAV_ACTION, "add");
		media("remove_favorite", "remove what is playing from favorites", FAVORITES, FAST,
				NluResult.SLOT_FAV_ACTION, "remove");
		media("bass_up", "more bass", EQUALIZER, FAST, NluResult.SLOT_EQ_TARGET, "bass",
				NluResult.SLOT_EQ_DELTA, "1");
		media("bass_down", "less bass", EQUALIZER, FAST, NluResult.SLOT_EQ_TARGET, "bass",
				NluResult.SLOT_EQ_DELTA, "-1");
		media("treble_up", "more treble", EQUALIZER, FAST, NluResult.SLOT_EQ_TARGET, "treble",
				NluResult.SLOT_EQ_DELTA, "1");
		media("treble_down", "less treble", EQUALIZER, FAST, NluResult.SLOT_EQ_TARGET, "treble",
				NluResult.SLOT_EQ_DELTA, "-1");
		media("surround_up", "stronger surround (virtualizer)", EQUALIZER, FAST,
				NluResult.SLOT_EQ_TARGET, "virtualizer", NluResult.SLOT_EQ_DELTA, "1");
		media("surround_down", "weaker surround (virtualizer)", EQUALIZER, FAST,
				NluResult.SLOT_EQ_TARGET, "virtualizer", NluResult.SLOT_EQ_DELTA, "-1");
		media("request_history", "what the user asked for recently", HISTORY, FAST);
		media("show_memory", "what you remember about the user", MEMORY_MANAGE, FAST,
				NluResult.SLOT_MEMORY_ACTION, "show");
		media("forget", "forget something about the user", MEMORY_MANAGE, FAST,
				NluResult.SLOT_MEMORY_ACTION, "forget", NluResult.SLOT_SUBJECT, "{}");
		media("clear_memory", "erase everything you remember, only if clearly asked", MEMORY_MANAGE, FAST,
				NluResult.SLOT_MEMORY_ACTION, "clear");
		media("help", "what you can do", HELP, FAST);
		media("confirm", "the user says yes to your question", CONFIRM, FAST);
		media("deny", "the user says no or cancels", DENY, FAST);

		// The app's screen
		screen("open_section", "value: youtube, browser, folders, favorites, playlists, tv, " +
				"settings, equalizer or assistant", "open {} tab", SLOW);
		screen("scroll", "value: up, down, left or right", "scroll {}", FAST);
		screen("go_back", "go back", "go back", FAST);
		screen("open_menu", "open the app's menu", "open menu", FAST);
		screen("show_numbers", "number what can be tapped on the screen", "show numbers", FAST);

		// The look and the settings of the app
		custom("set_setting", "change a setting; value: name=value, for numbers +x or -x changes " +
				"the current one (sizes: 1 is normal, +0.2 is bigger); kind: car or phone only if the " +
				"user names the screen. Settings: " + Customizer.describeSettings());
		custom("reset_setting", "put one setting back to its default; value: its name");
		custom("hide_item", "hide a tab of the nav bar or a player button; value: tabs:name or " +
				"buttons:name. Tabs: folders, favorites, playlists, assistant, youtube, webbrowser, " +
				"tv and other addons. Buttons: previous, rewind, forward, next");
		custom("show_item", "show a hidden tab or button again; value as for hide_item");
		custom("move_item", "move a tab or button; value: tabs:name=position or " +
				"buttons:name=position, position is a number from 1, first or last; buttons also " +
				"have play_pause, tabs also have menu");
		custom("reset_layout", "normal order with nothing hidden; value: tabs or buttons");
		custom("set_color", "color of a tab of the nav bar; value: tab:primary=#RRGGBB or " +
				"tab:secondary=#RRGGBB. Primary is the icon and label, secondary is the background " +
				"behind them; use primary if the user doesn't say. Tabs as for hide_item and also " +
				"menu, or all for every tab");
		custom("reset_color", "back to the theme colors; value: tab, tab:primary, tab:secondary " +
				"or all");
		custom("undo_change", "undo the last change of settings, colors, tabs or buttons");
		custom("list_customizations", "tell what can be changed");

		// YouTube and the browser
		page("page_search", "search on the YouTube or browser page", "search for {}", SLOW);
		add("open_website", "open an address or site in the browser", SLOW, (h, s) -> s.value.isEmpty() ?
				null : h.screen("open browser tab").then(x -> h.page("open " + s.value)));
		page("click", "click or play the thing with this name on the page", "play {}", SLOW);
		page("open_result", "open result or video number value (digits)", "open number {}", SLOW);
		page("hide_numbers", "hide the numbers of the page", "hide numbers", FAST);
		page("page_back", "previous web page", "previous page", SLOW);
		page("next_page", "next page of results", "next page", SLOW);
		page("load_more", "load more results", "load more", SLOW);
		page("reload", "reload the page", "reload", SLOW);
		page("scroll_to", "value: top or bottom of the page", "scroll to {}", FAST);
		page("zoom_in", "bigger page text", "zoom in", FAST);
		page("zoom_out", "smaller page text", "zoom out", FAST);
		page("zoom_reset", "normal page text size", "reset zoom", FAST);
		page("desktop_site", "desktop version of the site", "desktop mode on", SLOW);
		page("mobile_site", "mobile version of the site", "mobile mode", SLOW);
		page("find_on_page", "highlight words on the page", "find on page {}", FAST);
		page("find_next", "next highlighted match", "find next", FAST);
		page("find_previous", "previous highlighted match", "find previous", FAST);
		page("full_screen", "video full screen", "full screen", FAST);
		page("exit_full_screen", "leave full screen", "exit full screen", FAST);
		page("mute", "mute", "mute", FAST);
		page("unmute", "unmute", "unmute", FAST);
		page("captions_on", "show subtitles of the video", "captions on", FAST);
		page("captions_off", "hide subtitles of the video", "captions off", FAST);
		page("quality", "video quality, value such as 720p", "quality {}", FAST);
		page("loop_on", "keep repeating the video", "loop on", FAST);
		page("loop_off", "stop repeating the video", "loop off", FAST);
		page("restart", "start the video again", "restart", FAST);
		page("sleep_timer", "stop the video after value minutes (digits)", "sleep timer {} minutes", FAST);
		page("cancel_sleep_timer", "cancel the sleep timer", "cancel sleep timer", FAST);
		page("skip_ad", "skip the advertisement", "skip ad", FAST);
		page("skip_sponsor", "skip the sponsor segment (YouTube)", "skip sponsor", FAST);
		page("highlight", "jump to the best part of the video (YouTube)", "go to highlight", FAST);
		page("like", "like the video", "like this video", FAST);
		page("unlike", "remove the like", "unlike", FAST);
		page("watch_later", "save the video to watch later", "watch later", FAST);
		page("add_bookmark", "bookmark this page", "bookmark this page", FAST);
		page("remove_bookmark", "remove the bookmark of this page", "remove bookmark", FAST);
		page("open_bookmark", "open the bookmark with this name", "open bookmark {}", SLOW);
		page("list_bookmarks", "read out the bookmarks", "read my bookmarks", FAST);
		page("list_history", "read out the browsing history", "read my history", FAST);
		page("read_page", "read the page aloud", "read this page", FAST);
		page("read_headlines", "read the headlines or results aloud", "read the headlines", FAST);
		page("read_title", "say the title of the page or video", "what's the title", FAST);
		page("stop_reading", "stop reading aloud", "stop reading", FAST);
	}

	private AiActions() {
	}

	@Nullable
	static Action get(@NonNull String name) {
		return ALL.get(name.trim().toLowerCase(Locale.ROOT));
	}

	static Iterable<Action> all() {
		return ALL.values();
	}

	/** The list as the AI reads it. */
	@NonNull
	static String describe() {
		StringBuilder sb = new StringBuilder();
		for (Action a : ALL.values()) {
			sb.append('\n').append(a.name).append(": ").append(a.description);
		}
		return sb.toString();
	}

	private static void add(String name, String description, long settle,
													BiFunction<Host, NluResult.Step, FutureSupplier<String>> code) {
		ALL.put(name, new Action(name, description, settle, code));
	}

	private static void custom(String name, String description) {
		add(name, description, FAST, (h, s) -> h.customize(name, s.value, s.kind));
	}

	private static void page(String name, String description, String phrase, long settle) {
		add(name, description, settle, (h, s) -> {
			String cmd = fill(phrase, s.value);
			return (cmd == null) ? null : h.page(cmd);
		});
	}

	private static void screen(String name, String description, String phrase, long settle) {
		add(name, description, settle, (h, s) -> {
			String cmd = fill(phrase, s.value);
			return (cmd == null) ? null : h.screen(cmd);
		});
	}

	private static void playback(String name, String description, NluResult.Intent intent,
															 String phrase) {
		add(name, description, FAST, (h, s) -> h.onPage() ? h.page(phrase) :
				h.media(intent, Collections.emptyMap()));
	}

	/** @param slots pairs of slot name and value */
	private static void media(String name, String description, NluResult.Intent intent, long settle,
														String... slots) {
		add(name, description, settle, (h, s) -> {
			Map<String, String> m = new LinkedHashMap<>();
			for (int i = 0; i < slots.length; i += 2) {
				String v = fill(slots[i + 1], s.value);
				if (v == null) return null;
				m.put(slots[i], v);
			}
			return h.media(intent, m);
		});
	}

	@Nullable
	private static String fill(String template, String value) {
		if (!template.contains("{}")) return template;
		return value.isEmpty() ? null : template.replace("{}", value);
	}

	private static Map<String, String> slot(String name, String value) {
		return Collections.singletonMap(name, value);
	}

	@Nullable
	private static Integer number(String s) {
		try {
			return Integer.parseInt(s.startsWith("+") ? s.substring(1) : s);
		} catch (NumberFormatException e) {
			return null;
		}
	}
}
