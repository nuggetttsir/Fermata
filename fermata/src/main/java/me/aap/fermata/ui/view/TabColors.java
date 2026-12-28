package me.aap.fermata.ui.view;

import java.util.List;
import java.util.Locale;

import me.aap.utils.function.IntSupplier;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;

/**
 * The colors that the user chose for the tabs of the nav bar. Each tab, known by its short name
 * ("youtube", "folders"...), has a primary color - of the icon and the label - and a secondary one,
 * which is behind them.
 */
public final class TabColors {
	/** No color is chosen: the tab looks as the theme says. */
	public static final int THEME = 0;
	private static final String PREFIX = "TAB_COLOR_";

	private TabColors() {
	}

	public static int get(PreferenceStore store, String tab, boolean secondary) {
		return store.getIntPref(pref(tab, secondary));
	}

	/** @param color an opaque ARGB color or {@link #THEME} */
	public static void set(PreferenceStore store, String tab, boolean secondary, int color) {
		store.applyIntPref(pref(tab, secondary), color);
	}

	public static boolean isChanged(List<Pref<?>> prefs) {
		for (Pref<?> p : prefs) {
			if (p.getName().startsWith(PREFIX)) return true;
		}
		return false;
	}

	public static String hex(int color) {
		return String.format(Locale.US, "#%06X", color & 0xFFFFFF);
	}

	private static Pref<IntSupplier> pref(String tab, boolean secondary) {
		return Pref.i(PREFIX + (secondary ? "SECONDARY_" : "PRIMARY_") + tab, THEME);
	}
}
