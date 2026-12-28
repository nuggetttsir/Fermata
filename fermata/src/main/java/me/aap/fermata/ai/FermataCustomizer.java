package me.aap.fermata.ai;

import static me.aap.fermata.BuildConfig.AUTO;
import static me.aap.fermata.ui.activity.MainActivityPrefs.*;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import me.aap.fermata.media.pref.BrowsableItemPrefs;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.media.pref.PlaybackControlPrefs;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.fragment.NavBarMediator;
import me.aap.fermata.ui.view.ControlPanelView;
import me.aap.fermata.ui.view.TabColors;
import me.aap.utils.function.BooleanSupplier;
import me.aap.utils.function.DoubleSupplier;
import me.aap.utils.function.IntSupplier;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;

/**
 * Connects {@link Customizer} to the preferences of the app.
 *
 * @author Fermata AI assistant
 */
final class FermataCustomizer implements Customizer.Backend {
	private final MainActivityDelegate a;

	FermataCustomizer(MainActivityDelegate a) {
		this.a = a;
	}

	/** A preference and where it is kept. */
	private static final class Ref {
		final PreferenceStore store;
		final Pref<?> pref;

		Ref(PreferenceStore store, Pref<?> pref) {
			this.store = store;
			this.pref = pref;
		}
	}

	private Ref ref(String id, boolean car) {
		return switch (id) {
			case "theme" -> ui(car ? THEME_AA : THEME_MAIN);
			case "nav_bar_position" -> ui(car ? NAV_BAR_POS_AA : NAV_BAR_POS);
			case "nav_bar_size" -> ui(car ? NAV_BAR_SIZE_AA : NAV_BAR_SIZE);
			case "top_bar_size" -> ui(car ? TOOL_BAR_SIZE_AA : TOOL_BAR_SIZE);
			case "player_size" -> ui(car ? CONTROL_PANEL_SIZE_AA : CONTROL_PANEL_SIZE);
			case "text_size" -> ui(car ? TEXT_ICON_SIZE_AA : TEXT_ICON_SIZE);
			case "grid_view" -> ui(car ? GRID_VIEW_AA : GRID_VIEW);
			case "hide_bars" -> ui(car ? HIDE_BARS_AA : HIDE_BARS);
			case "fullscreen" -> ui(car ? FULLSCREEN_AA : FULLSCREEN);
			case "page_up_down_buttons" -> ui(car ? SHOW_PG_UP_DOWN_AA : SHOW_PG_UP_DOWN);
			case "clock" -> ui(CLOCK_POS);
			case "landscape_video" -> ui(LANDSCAPE_VIDEO);
			case "change_brightness" -> ui(CHANGE_BRIGHTNESS);
			case "brightness" -> ui(BRIGHTNESS);
			case "system_bars_on_video_touch" -> ui(SYS_BARS_ON_VIDEO_TOUCH);
			case "check_updates" -> ui(CHECK_UPDATES);
			case "title_number" -> lib(BrowsableItemPrefs.TITLE_SEQ_NUM);
			case "title_name" -> lib(BrowsableItemPrefs.TITLE_NAME);
			case "title_file_name" -> lib(BrowsableItemPrefs.TITLE_FILE_NAME);
			case "subtitle_name" -> lib(BrowsableItemPrefs.SUBTITLE_NAME);
			case "subtitle_file_name" -> lib(BrowsableItemPrefs.SUBTITLE_FILE_NAME);
			case "subtitle_album" -> lib(BrowsableItemPrefs.SUBTITLE_ALBUM);
			case "subtitle_artist" -> lib(BrowsableItemPrefs.SUBTITLE_ARTIST);
			case "subtitle_duration" -> lib(BrowsableItemPrefs.SUBTITLE_DURATION);
			case "track_icons" -> lib(BrowsableItemPrefs.SHOW_TRACK_ICONS);
			case "play_next" -> lib(BrowsableItemPrefs.PLAY_NEXT);
			case "video_scale" -> lib(MediaPrefs.VIDEO_SCALE);
			case "subtitles" -> lib(MediaPrefs.SUB_ENABLED);
			case "subtitle_size" -> lib(MediaPrefs.SUB_SIZE);
			case "skip_time" -> player(PlaybackControlPrefs.RW_FF_TIME);
			case "skip_unit" -> player(PlaybackControlPrefs.RW_FF_TIME_UNIT);
			case "long_skip_time" -> player(PlaybackControlPrefs.RW_FF_LONG_TIME);
			case "long_skip_unit" -> player(PlaybackControlPrefs.RW_FF_LONG_TIME_UNIT);
			case "play_pause_long_press_stops" -> player(PlaybackControlPrefs.PLAY_PAUSE_STOP);
			case "video_controls_start_delay" -> player(PlaybackControlPrefs.VIDEO_CONTROL_START_DELAY);
			case "video_controls_touch_delay" -> player(PlaybackControlPrefs.VIDEO_CONTROL_TOUCH_DELAY);
			case "video_controls_seek_delay" -> player(PlaybackControlPrefs.VIDEO_CONTROL_SEEK_DELAY);
			default -> throw new IllegalArgumentException(id);
		};
	}

	private Ref ui(Pref<?> p) {
		return new Ref(a.getPrefs(), p);
	}

	private Ref lib(Pref<?> p) {
		return new Ref((PreferenceStore) a.getMediaSessionCallback().getMediaLib().getPrefs(), p);
	}

	private Ref player(Pref<?> p) {
		return new Ref(a.getMediaSessionCallback().getPlaybackControlPrefs(), p);
	}

	@Override
	public boolean hasCar() {
		return AUTO;
	}

	@Override
	public boolean inCar() {
		return AUTO && a.isCarActivity();
	}

	@Override
	@SuppressWarnings("unchecked")
	public Object get(String id, boolean car) {
		Ref r = ref(id, car);
		Object def = r.pref.getDefaultValue();
		if (def instanceof BooleanSupplier) return r.store.getBooleanPref((Pref<BooleanSupplier>) r.pref);
		if (def instanceof IntSupplier) return r.store.getIntPref((Pref<IntSupplier>) r.pref);
		return r.store.getFloatPref((Pref<DoubleSupplier>) r.pref);
	}

	@Override
	@SuppressWarnings("unchecked")
	public void set(String id, boolean car, Object value) {
		Ref r = ref(id, car);
		if (value instanceof Boolean v) {
			r.store.applyBooleanPref((Pref<BooleanSupplier>) r.pref, v);
		} else if (value instanceof Integer v) {
			r.store.applyIntPref((Pref<IntSupplier>) r.pref, v);
		} else {
			r.store.applyFloatPref((Pref<DoubleSupplier>) r.pref, (Float) value);
		}
	}

	/** The value that the app starts with. */
	Object defaultValue(String id, boolean car) {
		Object def = ref(id, car).pref.getDefaultValue();
		if (def instanceof BooleanSupplier b) return b.getAsBoolean();
		if (def instanceof IntSupplier i) return i.getAsInt();
		return (float) ((DoubleSupplier) def).getAsDouble();
	}

	@Override
	public List<String> order(String area) {
		return Customizer.TABS.equals(area) ? NavBarMediator.getTabs(a.getPrefs(), a.getPrefs().getNavBarPosPref(a))
				: ControlPanelView.getButtons(a.getPrefs());
	}

	@Override
	public Set<String> hidden(String area) {
		String[] h = a.getPrefs().getStringArrayPref(
				Customizer.TABS.equals(area) ? NAV_BAR_HIDDEN : PLAYER_HIDDEN);
		Set<String> set = new LinkedHashSet<>();
		if (h != null) {
			List<String> names = order(area);
			for (String s : h) {
				String n = Customizer.TABS.equals(area) ? NavBarMediator.shortName(s) : s;
				if (names.contains(n)) set.add(n);
			}
		}
		return set;
	}

	@Override
	public int tabColor(String tab, boolean secondary) {
		return TabColors.get(a.getPrefs(), tab, secondary);
	}

	@Override
	public void tabColor(String tab, boolean secondary, int color) {
		TabColors.set(a.getPrefs(), tab, secondary, color);
	}

	@Override
	public void layout(String area, List<String> order, Set<String> hidden) {
		String[] o = new ArrayList<>(order).toArray(new String[0]);
		String[] h = new ArrayList<>(hidden).toArray(new String[0]);
		if (Customizer.TABS.equals(area)) {
			NavBarMediator.setTabs(a.getPrefs(), o, h);
		} else {
			a.getPrefs().applyStringArrayPref(PLAYER_BUTTONS, o);
			a.getPrefs().applyStringArrayPref(PLAYER_HIDDEN, h);
		}
	}
}
