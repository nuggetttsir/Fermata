package me.aap.fermata.ai;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.function.Consumer;

/**
 * Everything of the app's look that the AI may change: the settings, the colors of the tabs and the
 * layout of the tabs and of the player buttons. Only what is listed here can be read or written.
 * To give the AI a new setting, add it to the list below and to {@link FermataCustomizer}.
 *
 * @author Fermata AI assistant
 */
final class Customizer {
	static final String TABS = "tabs";
	static final String BUTTONS = "buttons";
	/** These can be moved, but never hidden: without them there is no way back. */
	private static final List<String> REQUIRED = Arrays.asList("menu", "play_pause");
	private static final int MAX_UNDO = 30;

	/** The app as the customizer sees it. */
	interface Backend {
		boolean hasCar();

		boolean inCar();

		/** A Boolean, Integer or Float. */
		Object get(String id, boolean car);

		void set(String id, boolean car, Object value);

		/** All the items of the area in their current order, the hidden ones included. */
		List<String> order(String area);

		Set<String> hidden(String area);

		void layout(String area, List<String> order, Set<String> hidden);

		/** The color of a tab as ARGB, or 0 if it's the one of the theme. */
		int tabColor(String tab, boolean secondary);

		void tabColor(String tab, boolean secondary, int color);
	}

	static final class Result {
		final boolean ok;
		final String message;

		private Result(boolean ok, String message) {
			this.ok = ok;
			this.message = message;
		}
	}

	private enum Type {BOOL, INT, FLOAT, CHOICE}

	static final class Setting {
		final String id;
		private final Type type;
		private final float min;
		private final float max;
		private final List<String> choices;
		/** True if the car screen has its own value of this setting. */
		final boolean perCar;

		private Setting(String id, Type type, float min, float max, boolean perCar, String... choices) {
			this.id = id;
			this.type = type;
			this.min = min;
			this.max = max;
			this.perCar = perCar;
			this.choices = Arrays.asList(choices);
		}

		private String describe() {
			return switch (type) {
				case BOOL -> id + " (on/off)";
				case CHOICE -> id + " (" + String.join("/", choices) + ")";
				default -> id + " (" + format(min) + " to " + format(max) + ")";
			};
		}

		/** Returns null if the text is not a value of this setting. */
		private Object parse(String text, Object current) {
			String v = text.trim().toLowerCase(Locale.ROOT);
			switch (type) {
				case BOOL:
					if (v.matches("on|true|yes")) return true;
					if (v.matches("off|false|no")) return false;
					return v.equals("toggle") ? !((Boolean) current) : null;
				case CHOICE:
					int i = choices.indexOf(v.replace(' ', '_'));
					return (i < 0) ? null : i;
				default:
					try {
						// A sign means a change of the current value
						boolean relative = v.startsWith("+") || v.startsWith("-");
						float n = Float.parseFloat(v.startsWith("+") ? v.substring(1) : v);
						if (relative) n += ((Number) current).floatValue();
						if (Float.isNaN(n)) return null;
						n = Math.max(min, Math.min(max, n));
						if (type == Type.INT) return Math.round(n);
						return Math.round(n * 100) / 100f;
					} catch (NumberFormatException e) {
						return null;
					}
			}
		}

		private String show(Object value) {
			if (type == Type.BOOL) return ((Boolean) value) ? "on" : "off";
			if (type != Type.CHOICE) return format(((Number) value).floatValue());
			int i = (Integer) value;
			return ((i >= 0) && (i < choices.size())) ? choices.get(i).replace('_', ' ') :
					String.valueOf(i);
		}

		private static String format(float f) {
			return (f == (int) f) ? String.valueOf((int) f) : String.valueOf(f);
		}
	}

	static final Map<String, Setting> SETTINGS = new LinkedHashMap<>();

	static {
		choice("theme", true, "dark", "light", "system", "black", "star_wars", "purple", "classic");
		choice("nav_bar_position", true, "bottom", "left", "right");
		number("nav_bar_size", Type.FLOAT, 0.5f, 2, true);
		number("top_bar_size", Type.FLOAT, 0.5f, 2, true);
		number("player_size", Type.FLOAT, 0.5f, 2, true);
		number("text_size", Type.FLOAT, 0.5f, 2, true);
		bool("grid_view", true);
		bool("hide_bars", true);
		bool("fullscreen", true);
		bool("page_up_down_buttons", true);
		choice("clock", false, "none", "left", "right", "center");
		bool("landscape_video", false);
		bool("change_brightness", false);
		number("brightness", Type.INT, 0, 255, false);
		bool("system_bars_on_video_touch", false);
		bool("check_updates", false);
		bool("title_number", false);
		bool("title_name", false);
		bool("title_file_name", false);
		bool("subtitle_name", false);
		bool("subtitle_file_name", false);
		bool("subtitle_album", false);
		bool("subtitle_artist", false);
		bool("subtitle_duration", false);
		bool("track_icons", false);
		bool("play_next", false);
		choice("video_scale", false, "best", "fill", "original", "4:3", "16:9");
		bool("subtitles", false);
		number("subtitle_size", Type.FLOAT, 0.5f, 2, false);
		number("skip_time", Type.INT, 1, 60, false);
		choice("skip_unit", false, "seconds", "minutes", "percent");
		number("long_skip_time", Type.INT, 1, 60, false);
		choice("long_skip_unit", false, "seconds", "minutes", "percent");
		bool("play_pause_long_press_stops", false);
		number("video_controls_start_delay", Type.INT, 0, 60, false);
		number("video_controls_touch_delay", Type.INT, 0, 60, false);
		number("video_controls_seek_delay", Type.INT, 0, 60, false);
	}

	private static void bool(String id, boolean perCar) {
		SETTINGS.put(id, new Setting(id, Type.BOOL, 0, 1, perCar));
	}

	private static void number(String id, Type type, float min, float max, boolean perCar) {
		SETTINGS.put(id, new Setting(id, type, min, max, perCar));
	}

	private static void choice(String id, boolean perCar, String... choices) {
		SETTINGS.put(id, new Setting(id, Type.CHOICE, 0, choices.length - 1, perCar, choices));
	}

	/** The changes of each request, so that "undo" takes back all of it. */
	private final Deque<List<Consumer<Backend>>> undo = new ArrayDeque<>();
	private boolean newRequest = true;

	void beginRequest() {
		newRequest = true;
	}

	static String describeSettings() {
		StringBuilder sb = new StringBuilder();
		for (Setting s : SETTINGS.values()) sb.append(s.describe()).append(", ");
		return sb.substring(0, sb.length() - 2);
	}

	/** True for a change that rebuilds the screen: it's best made after all the other ones. */
	static boolean rebuildsScreen(String action, String value) {
		if (action.equals("undo_change")) return true;
		if (!action.equals("set_setting") && !action.equals("reset_setting")) return false;
		return value.startsWith("theme") || value.startsWith("nav_bar_position");
	}

	/** @param screen "car", "phone" or empty for the screen that is in use */
	Result set(Backend b, String assignment, String screen) {
		int eq = assignment.indexOf('=');
		if (eq < 0) return fail("I didn't get what to set it to.");
		Setting s = SETTINGS.get(key(assignment.substring(0, eq)));
		if (s == null) return fail("I can't change that setting.");
		if (screen.equals("car") && !b.hasCar()) return fail("This build has no car screen.");
		boolean car = isCar(b, screen) && s.perCar;
		Object old = b.get(s.id, car);
		Object value = s.parse(assignment.substring(eq + 1), old);
		if (value == null) return fail("That's not a value for " + name(s.id) + ": " + s.describe());
		if (value.equals(old)) return ok(name(s.id) + " is already " + s.show(old) + ".");
		remember(x -> x.set(s.id, car, old));
		b.set(s.id, car, value);
		return ok(name(s.id) + " is now " + s.show(value) + ".");
	}

	/** @param defaultValue gives the value that the app starts with */
	Result reset(Backend b, String id, String screen, Defaults defaultValue) {
		Setting s = SETTINGS.get(key(id));
		if (s == null) return fail("I can't change that setting.");
		boolean car = isCar(b, screen) && s.perCar;
		Object old = b.get(s.id, car);
		Object value = defaultValue.get(s.id, car);
		remember(x -> x.set(s.id, car, old));
		b.set(s.id, car, value);
		return ok(name(s.id) + " is back to " + s.show(value) + ".");
	}

	interface Defaults {
		Object get(String id, boolean car);
	}

	/** @param spec "tabs:name" or "buttons:name" */
	Result show(Backend b, String spec, boolean show) {
		Item item = item(b, spec);
		if (item == null) return fail("I couldn't find that tab or button.");
		if (!show && REQUIRED.contains(item.name)) {
			return fail("I keep " + name(item.name) + " so that you can't get stuck.");
		}
		Set<String> hidden = new LinkedHashSet<>(b.hidden(item.area));
		if (show ? !hidden.remove(item.name) : !hidden.add(item.name)) {
			return ok(name(item.name) + " is already " + (show ? "shown." : "hidden."));
		}
		change(b, item.area, b.order(item.area), hidden);
		return ok(name(item.name) + (show ? " is shown." : " is hidden."));
	}

	/** @param spec "tabs:name=position", the position being a number from 1, first or last */
	Result move(Backend b, String spec) {
		int eq = spec.indexOf('=');
		Item item = (eq < 0) ? null : item(b, spec.substring(0, eq));
		if (item == null) return fail("I couldn't find that tab or button.");
		List<String> order = new ArrayList<>(b.order(item.area));
		String to = spec.substring(eq + 1).trim().toLowerCase(Locale.ROOT);
		int pos;
		try {
			pos = to.equals("first") ? 1 : to.equals("last") ? order.size() : Integer.parseInt(to);
		} catch (NumberFormatException e) {
			return fail("I didn't get where to move it.");
		}
		pos = Math.max(1, Math.min(order.size(), pos));
		order.remove(item.name);
		order.add(pos - 1, item.name);
		change(b, item.area, order, b.hidden(item.area));
		return ok(name(item.name) + " is now number " + pos + ".");
	}

	Result resetLayout(Backend b, String area) {
		String a = area.trim().toLowerCase(Locale.ROOT);
		if (!a.equals(TABS) && !a.equals(BUTTONS)) return fail("Tabs or buttons?");
		// An empty order means the order of the app
		change(b, a, Collections.emptyList(), Collections.emptySet());
		return ok("The " + a + " are back to normal.");
	}

	private static final Map<String, Integer> COLORS = new LinkedHashMap<>();

	static {
		COLORS.put("red", 0xFFFF0000);
		COLORS.put("orange", 0xFFFF6D00);
		COLORS.put("yellow", 0xFFFFD600);
		COLORS.put("green", 0xFF00C853);
		COLORS.put("teal", 0xFF00BFA5);
		COLORS.put("cyan", 0xFF00E5FF);
		COLORS.put("blue", 0xFF2962FF);
		COLORS.put("purple", 0xFFAA00FF);
		COLORS.put("pink", 0xFFFF4081);
		COLORS.put("brown", 0xFF795548);
		COLORS.put("gray", 0xFF9E9E9E);
		COLORS.put("grey", 0xFF9E9E9E);
		COLORS.put("black", 0xFF000000);
		COLORS.put("white", 0xFFFFFFFF);
	}

	/** @param spec "tab:primary=color" or "tab:secondary=color", the tab may be "all" */
	Result setColor(Backend b, String spec) {
		int eq = spec.indexOf('=');
		ColorTarget t = (eq < 0) ? null : colorTarget(b, spec.substring(0, eq));
		if ((t == null) || (t.parts.length != 1)) {
			return fail("I need a tab, and whether it's the primary or the secondary color.");
		}
		String value = spec.substring(eq + 1).trim();
		Integer color = parseColor(value);
		if (color == null) return fail("I don't know that color.");
		for (String tab : t.tabs) applyColor(b, tab, t.parts[0], color);
		// A hex code read aloud says nothing to the user
		String said = value.startsWith("#") ? "changed" : "now " + value.toLowerCase(Locale.ROOT);
		return ok("The " + t.part() + " of " + t.label + " is " + said + ".");
	}

	/** @param spec "tab", "tab:primary", "tab:secondary" or "all" */
	Result resetColor(Backend b, String spec) {
		ColorTarget t = colorTarget(b, spec);
		if (t == null) return fail("I couldn't find that tab.");
		for (String tab : t.tabs) {
			for (boolean secondary : t.parts) applyColor(b, tab, secondary, 0);
		}
		String are = (t.parts.length == 1) ? " is" : " are";
		return ok("The " + t.part() + " of " + t.label + are + " back to the theme.");
	}

	private void applyColor(Backend b, String tab, boolean secondary, int color) {
		int old = b.tabColor(tab, secondary);
		if (old == color) return;
		remember(x -> x.tabColor(tab, secondary, old));
		b.tabColor(tab, secondary, color);
	}

	private static final class ColorTarget {
		final List<String> tabs;
		/** False stands for the primary color, true for the secondary one. */
		final boolean[] parts;
		final String label;

		ColorTarget(List<String> tabs, boolean[] parts, String label) {
			this.tabs = tabs;
			this.parts = parts;
			this.label = label;
		}

		String part() {
			if (parts.length != 1) return "colors";
			return parts[0] ? "secondary color" : "primary color";
		}
	}

	private static ColorTarget colorTarget(Backend b, String spec) {
		int colon = spec.indexOf(':');
		String tab = ((colon < 0) ? spec : spec.substring(0, colon)).trim().toLowerCase(Locale.ROOT);
		String part = (colon < 0) ? "" : spec.substring(colon + 1).trim().toLowerCase(Locale.ROOT);
		boolean[] parts;

		switch (part) {
			case "" -> parts = new boolean[]{false, true};
			case "primary" -> parts = new boolean[]{false};
			case "secondary" -> parts = new boolean[]{true};
			default -> {
				return null;
			}
		}

		if (tab.equals("all")) return new ColorTarget(b.order(TABS), parts, "every tab");
		if (tab.endsWith(" tab")) tab = tab.substring(0, tab.length() - 4);
		Item item = item(b, TABS + ':' + tab);
		if (item == null) return null;
		return new ColorTarget(Collections.singletonList(item.name), parts,
				"the " + item.name + " tab");
	}

	/** Returns null if the text is neither #RGB, #RRGGBB nor a known name. */
	static Integer parseColor(String text) {
		String v = text.trim().toLowerCase(Locale.ROOT);
		if (v.matches("#[0-9a-f]{3}")) {
			v = "#" + v.charAt(1) + v.charAt(1) + v.charAt(2) + v.charAt(2) + v.charAt(3) + v.charAt(3);
		}
		if (v.matches("#[0-9a-f]{6}")) return 0xFF000000 | Integer.parseInt(v.substring(1), 16);
		return COLORS.get(v);
	}

	Result undo(Backend b) {
		List<Consumer<Backend>> changes = undo.pollLast();
		if (changes == null) return fail("There's nothing to undo.");
		for (int i = changes.size() - 1; i >= 0; i--) changes.get(i).accept(b);
		newRequest = true;
		return ok("Undone.");
	}

	Result list(Backend b) {
		return ok("You can change the primary and secondary color of each tab. Tabs: " +
				String.join(", ", b.order(TABS)) + ". Player buttons: " +
				String.join(", ", b.order(BUTTONS)) + ". Settings: " +
				String.join(", ", SETTINGS.keySet()).replace('_', ' ') + ".");
	}

	private void change(Backend b, String area, List<String> order, Set<String> hidden) {
		List<String> oldOrder = new ArrayList<>(b.order(area));
		Set<String> oldHidden = new LinkedHashSet<>(b.hidden(area));
		remember(x -> x.layout(area, oldOrder, oldHidden));
		b.layout(area, order, hidden);
	}

	private void remember(Consumer<Backend> revert) {
		if (newRequest || undo.isEmpty()) {
			undo.add(new ArrayList<>());
			if (undo.size() > MAX_UNDO) undo.removeFirst();
			newRequest = false;
		}
		undo.getLast().add(revert);
	}

	private static final class Item {
		final String area;
		final String name;

		Item(String area, String name) {
			this.area = area;
			this.name = name;
		}
	}

	private static Item item(Backend b, String spec) {
		int colon = spec.indexOf(':');
		if (colon < 0) return null;
		String area = spec.substring(0, colon).trim().toLowerCase(Locale.ROOT);
		if (!area.equals(TABS) && !area.equals(BUTTONS)) return null;
		String wanted = squash(spec.substring(colon + 1));
		if (wanted.equals("browser") || wanted.equals("web")) wanted = "webbrowser";
		for (String name : b.order(area)) {
			if (squash(name).equals(wanted)) return new Item(area, name);
		}
		return null;
	}

	private static String squash(String s) {
		return s.toLowerCase(Locale.ROOT).replaceAll("[ _-]", "");
	}

	private static boolean isCar(Backend b, String screen) {
		if (screen.equals("phone")) return false;
		return b.hasCar() && (screen.equals("car") || b.inCar());
	}

	private static String key(String s) {
		return s.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
	}

	private static String name(String id) {
		String s = id.replace('_', ' ');
		return Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	private static Result ok(String message) {
		return new Result(true, message);
	}

	private static Result fail(String message) {
		return new Result(false, message);
	}
}
