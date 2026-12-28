package me.aap.fermata.ui.fragment;

import static android.view.View.FOCUS_DOWN;
import static android.view.View.FOCUS_LEFT;
import static android.view.View.FOCUS_RIGHT;
import static android.view.View.FOCUS_UP;
import static me.aap.fermata.BuildConfig.VERSION_CODE;
import static me.aap.fermata.BuildConfig.VERSION_NAME;
import static me.aap.utils.collection.CollectionUtils.newLinkedHashSet;
import static me.aap.utils.ui.UiUtils.isVisible;
import static me.aap.utils.ui.UiUtils.showInfo;
import static me.aap.utils.ui.view.NavBarItem.create;
import static me.aap.utils.ui.view.NavBarView.POSITION_LEFT;
import static me.aap.utils.ui.view.NavBarView.POSITION_RIGHT;

import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.view.View;

import androidx.annotation.IdRes;
import androidx.annotation.Nullable;
import androidx.core.text.HtmlCompat;
import androidx.core.widget.TextViewCompat;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.addon.AddonInfo;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.FermataAddon;
import me.aap.fermata.addon.FermataFragmentAddon;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.view.BodyLayout;
import me.aap.fermata.ui.view.ControlPanelView;
import me.aap.fermata.ui.view.MediaItemListView;
import me.aap.fermata.ui.view.TabColors;
import me.aap.fermata.util.Utils;
import me.aap.utils.collection.CollectionUtils;
import me.aap.utils.function.Supplier;
import me.aap.utils.holder.IntHolder;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;
import me.aap.utils.ui.UiUtils;
import me.aap.utils.ui.activity.ActivityDelegate;
import me.aap.utils.ui.fragment.ActivityFragment;
import me.aap.utils.ui.fragment.GenericFragment;
import me.aap.utils.ui.menu.OverlayMenu;
import me.aap.utils.ui.menu.OverlayMenuItem;
import me.aap.utils.ui.menu.OverlayMenuItemView;
import me.aap.utils.ui.view.NavBarItem;
import me.aap.utils.ui.view.NavBarView;
import me.aap.utils.ui.view.NavButtonView;
import me.aap.utils.ui.view.PrefNavBarMediator;
import me.aap.utils.ui.view.ScalableTextView;
import me.aap.utils.ui.view.ToolBarView;

/**
 * @author Andrey Pavlenko
 */
public class NavBarMediator extends PrefNavBarMediator
		implements AddonManager.Listener, OverlayMenu.SelectionHandler {
	private static final Pref<Supplier<String[]>> PREF_B =
			Pref.sa("NAV_BAR_ITEMS_B", (String[]) null);
	private static final Pref<Supplier<String[]>> PREF_L =
			Pref.sa("NAV_BAR_ITEMS_L", (String[]) null);
	private static final Pref<Supplier<String[]>> PREF_R =
			Pref.sa("NAV_BAR_ITEMS_R", (String[]) null);

	@Override
	protected Collection<NavBarItem> getItems(NavBarView nb) {
		int max = nb.suggestItemCount() - 1;
		Collection<String> names = new ArrayList<>(getLayout(nb));
		String[] hidden = getPreferenceStore(nb).getStringArrayPref(MainActivityPrefs.NAV_BAR_HIDDEN);
		if (hidden != null) {
			for (String h : hidden) {
				if (!"menu".equals(h)) names.remove(h);
			}
		}
		List<NavBarItem> items = new ArrayList<>(names.size());
		AddonManager amgr = getAddonManager();
		Context ctx = nb.getContext();

			for (String name : names) {
				switch (name) {
					case "folders":
						items.add(
								create(ctx, R.id.folders_fragment, me.aap.utils.R.drawable.folder, R.string.folders,
										items.size() < max));
						continue;
					case "favorites":
						items.add(
								create(ctx, R.id.favorites_fragment, R.drawable.favorite_filled, R.string.favorites,
										items.size() < max));
						continue;
					case "playlists":
						items.add(create(ctx, R.id.playlists_fragment, R.drawable.playlist, R.string.playlists,
								items.size() < max));
						continue;
					case "assistant":
						if (FermataApplication.get().getPreferenceStore()
								.getBooleanPref(me.aap.fermata.ai.AssistantPrefs.ASSISTANT_ENABLED)) {
							items.add(create(ctx, R.id.assistant_fragment, R.drawable.assistant,
									R.string.assistant_title, items.size() < max));
						}
						continue;
					case "menu":
						items.add(create(ctx, R.id.menu, me.aap.utils.R.drawable.menu, R.string.menu,
								items.size() < max));
						continue;
				}

			FermataAddon a = amgr.getAddon(name);
			if (a instanceof FermataFragmentAddon) {
				AddonInfo ai = a.getInfo();
				items.add(create(ctx, a.getAddonId(), ai.icon, ai.addonName, items.size() < max));
				continue;
			}
			Log.e("Unknown NavBarItem name: ", name);
		}

		return items;
	}

	@Override
	public void addView(NavBarView nb, View v, @IdRes int id, View.OnClickListener onClick) {
		super.addView(nb, v, id, onClick);
		if (v instanceof NavButtonView b) applyColors(b);
	}

	@Override
	protected NavButtonView.Ext setExtButton(@Nullable NavBarView nb, NavBarItem i) {
		NavButtonView.Ext b = super.setExtButton(nb, i);
		// The same button now stands for another tab
		applyColors(b);
		return b;
	}

	@Override
	protected void decorateExtItem(OverlayMenuItemView view, NavBarItem item,
																 ColorStateList themeTint) {
		PreferenceStore store = MainActivityDelegate.get(view.getContext()).getPrefs();
		String tab = shortName(idToName(item.getId()));
		int primary = TabColors.get(store, tab, false);
		int secondary = TabColors.get(store, tab, true);
		ColorStateList tint =
				(primary == TabColors.THEME) ? themeTint : ColorStateList.valueOf(primary);
		view.setTextColor(tint);
		TextViewCompat.setCompoundDrawableTintList(view, tint);
		if (secondary != TabColors.THEME) NavButtonView.fillBehind(view, secondary);
	}

	private void applyColors(NavButtonView b) {
		PreferenceStore store = getPreferenceStore(b.getNavBar());
		String tab = shortName(idToName(b.getId()));
		b.setColors(TabColors.get(store, tab, false), TabColors.get(store, tab, true));
	}

	@Override
	protected boolean canSwap(NavBarView nb) {
		return true;
	}

	@Override
	protected boolean swap(NavBarView nb, @IdRes int id1, @IdRes int id2) {
		List<String> names = new ArrayList<>(getLayout(nb));
		String name1 = idToName(id1);
		String name2 = idToName(id2);
		int idx1 = names.indexOf(name1);
		int idx2 = names.indexOf(name2);

		if ((idx1 != -1) && (idx2 != -1)) {
			Collections.swap(names, idx1, idx2);
			getPreferenceStore(nb).applyStringArrayPref(getPref(nb), names.toArray(new String[0]));
			return true;
		} else {
			Log.e("Unable to swap ", name1, " and ", name2);
			return false;
		}
	}

	@Override
	public void enable(NavBarView nb, ActivityFragment f) {
		super.enable(nb, f);
		FermataApplication.get().getAddonManager().addBroadcastListener(this);
	}

	@Override
	public void disable(NavBarView nb) {
		super.disable(nb);
		FermataApplication.get().getAddonManager().removeBroadcastListener(this);
	}

	@Override
	public void onAddonChanged(AddonManager mgr, AddonInfo info, boolean installed) {
		NavBarView nb = navBar;
		if (nb != null) reload(nb);
	}

	@Override
	protected PreferenceStore getPreferenceStore(NavBarView nb) {
		return MainActivityDelegate.get(nb.getContext()).getPrefs();
	}

	@Override
	protected Pref<Supplier<String[]>> getPref(NavBarView nb) {
		return getPref(nb.getPosition());
	}

	@Override
	public void itemSelected(View item, int id, ActivityDelegate a) {
		if (id == R.id.menu) {
			showMenu(MainActivityDelegate.get(item.getContext()));
		} else {
			super.itemSelected(item, id, a);
		}
	}

	@Override
	protected boolean extItemSelected(OverlayMenuItem item) {
		if (item.getItemId() == R.id.menu) {
			NavButtonView.Ext ext = getExtButton();

			if ((ext != null) && !ext.isSelected()) {
				NavBarItem i = item.getData();
				setExtButton(null, i);
			}

			showMenu(MainActivityDelegate.get(item.getContext()));
			return true;
		} else {
			return super.extItemSelected(item);
		}
	}

	@Override
	public void itemReselected(View item, int id, ActivityDelegate a) {
		BodyLayout b = ((MainActivityDelegate) a).getBody();
		if (b.isVideoMode()) b.setMode(BodyLayout.Mode.BOTH);
		else super.itemReselected(item, id, a);
	}

	@Nullable
	@Override
	public View focusSearch(NavBarView nb, View focused, int direction) {
		if (direction == FOCUS_UP) {
			if (!nb.isBottom()) return null;
			Context ctx = nb.getContext();
			ControlPanelView p = MainActivityDelegate.get(ctx).getControlPanel();
			return isVisible(p) ? p.focusSearch() : MediaItemListView.focusSearchLast(ctx, focused);
		} else if (direction == FOCUS_DOWN) {
			if (!nb.isBottom()) return null;
			Context ctx = nb.getContext();
			ToolBarView tb = MainActivityDelegate.get(ctx).getToolBar();
			if (isVisible(tb)) return tb.focusSearch();
		} else if (direction == FOCUS_RIGHT) {
			if (nb.isLeft()) return MediaItemListView.focusSearchActive(nb.getContext(), focused);
		} else if (direction == FOCUS_LEFT) {
			if (nb.isRight()) return MediaItemListView.focusSearchActive(nb.getContext(), focused);
		}

		return null;
	}

	@Override
	public void showMenu(NavBarView nb) {
		showMenu(MainActivityDelegate.get(nb.getContext()));
	}

	public void showMenu(MainActivityDelegate a) {
		OverlayMenu menu = a.findViewById(R.id.nav_menu_view);
		menu.show(b -> {
			b.setSelectionHandler(this);

			if (a.hasCurrent())
				b.addItem(R.id.nav_got_to_current, R.drawable.go_to_current, R.string.got_to_current);

			ActivityFragment f = a.getActiveFragment();
			if (f instanceof MainActivityFragment) ((MainActivityFragment) f).contributeToNavBarMenu(b);

			b.addItem(R.id.nav_about, R.drawable.about, R.string.about);
			b.addItem(R.id.settings_fragment, R.drawable.settings, R.string.settings);
			if (BuildConfig.AUTO) b.addItem(R.id.nav_donate, R.drawable.coffee, R.string.donate);
			b.addItem(R.id.nav_exit, R.drawable.exit, a.isCarActivityNotMirror() ? R.string.restart : R.string.exit);
		});
	}

	@Override
	public boolean menuItemSelected(OverlayMenuItem item) {
		int itemId = item.getItemId();
		if (itemId == R.id.nav_got_to_current) {
			MainActivityDelegate.get(item.getContext()).goToCurrent();
			return true;
		} else if (itemId == R.id.nav_about) {
			MainActivityDelegate a = MainActivityDelegate.get(item.getContext());
			if (!(a.showFragment(me.aap.utils.R.id.generic_fragment) instanceof GenericFragment f))
				return false;
			f.setTitle(item.getContext().getString(R.string.about));
			f.setContentProvider(g -> {
				Context ctx = g.getContext();
				ScalableTextView v = new ScalableTextView(ctx);
				String url = "https://github.com/AndreyPavlenko/Fermata";
				String html = ctx.getString(R.string.about_html, VERSION_NAME, VERSION_CODE, url);
				int pad = UiUtils.toIntPx(ctx, 10);
				v.setPadding(pad, pad, pad, pad);
				v.setText(HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_LEGACY));
				v.setOnClickListener(t -> openUrl(t.getContext(), url));
				g.addView(v);
			});
			return true;
		} else if (itemId == R.id.settings_fragment) {
			MainActivityDelegate.get(item.getContext()).showFragment(R.id.settings_fragment);
			return true;
		} else if (itemId == R.id.nav_exit) {
			MainActivityDelegate a = MainActivityDelegate.get(item.getContext());
			a.finish();
			if (a.isCarActivityNotMirror()) {
				a.getHandler().postDelayed(() -> System.exit(0), 500);
			}
			return true;
		}
		MainActivityDelegate a;
		if (BuildConfig.AUTO && (item.getItemId() == R.id.nav_donate)) {
			Context ctx = item.getContext();
			a = MainActivityDelegate.get(ctx);

			DialogInterface.OnClickListener ok = (d, i) -> {
				IntHolder selection = new IntHolder();
				String[] wallets = new String[]{"PayPal", "CloudTips", "Yandex",};
				String[] urls =
						new String[]{"https://www.paypal.com/donate/?hosted_button_id=NP5Q3YDSCJ98N",
								"https://pay.cloudtips.ru/p/a03a73da", "https://yoomoney.ru/to/410014661137336"};

				a.createDialogBuilder().setTitle(R.drawable.coffee, R.string.donate)
						.setSingleChoiceItems(wallets, 0, (dlg, which) -> selection.value = which)
						.setNegativeButton(android.R.string.cancel, null)
						.setPositiveButton(android.R.string.ok, (d1, w1) -> openUrl(ctx,
								urls[selection.value]))
						.show();
			};

			a.createDialogBuilder().setTitle(R.drawable.coffee, R.string.donate)
					.setMessage(R.string.donate_text).setNegativeButton(android.R.string.cancel, null)
					.setPositiveButton(android.R.string.ok, ok).show();

			return true;
		}

		return false;
	}

	private static void openUrl(Context ctx, String url) {
		if (!Utils.openUrl(ctx, url)) showInfo(ctx, R.string.use_phone_for_donation);
	}

	@Override
	public void onPreferenceChanged(PreferenceStore store, List<Pref<?>> prefs) {
		NavBarView nb = navBar;
		if ((nb != null) && prefs.contains(MainActivityPrefs.NAV_BAR_HIDDEN)) {
			reload(nb);
		} else if ((nb != null) && TabColors.isChanged(prefs)) {
			// No reload: a color being picked changes many times a second
			for (int i = 0, n = nb.getChildCount(); i < n; i++) {
				if (nb.getChildAt(i) instanceof NavButtonView b) applyColors(b);
			}
		} else {
			super.onPreferenceChanged(store, prefs);
		}
	}

	private Collection<String> getLayout(NavBarView nb) {
		return getLayout(getPreferenceStore(nb), getPref(nb));
	}

	/** All the tabs in the order of the nav bar at this position, the hidden ones included. */
	public static List<String> getTabs(PreferenceStore store, int position) {
		List<String> names = new ArrayList<>();
		for (String n : getLayout(store, getPref(position))) names.add(shortName(n));
		return names;
	}

	/** Applies the order, by the names of {@link #getTabs}, and hides the given tabs. */
	public static void setTabs(PreferenceStore store, String[] order, String[] hidden) {
		Collection<String> all = getLayout(store, PREF_B);
		String[] items = toItems(order, all);
		store.applyStringArrayPref(PREF_B, items);
		store.applyStringArrayPref(PREF_L, items);
		store.applyStringArrayPref(PREF_R, items);
		// The hidden ones are kept by their short names
		store.applyStringArrayPref(MainActivityPrefs.NAV_BAR_HIDDEN, toItems(hidden, all));
	}

	private static String[] toItems(String[] shortNames, Collection<String> all) {
		List<String> items = new ArrayList<>(shortNames.length);
		for (String s : shortNames) {
			for (String n : all) {
				if (shortName(n).equals(s)) {
					items.add(n);
					break;
				}
			}
		}
		return items.toArray(new String[0]);
	}

	/** The label of the tab with this short name. */
	public static String getTabTitle(Context ctx, String tab) {
		switch (tab) {
			case "folders":
				return ctx.getString(R.string.folders);
			case "favorites":
				return ctx.getString(R.string.favorites);
			case "playlists":
				return ctx.getString(R.string.playlists);
			case "assistant":
				return ctx.getString(R.string.assistant_title);
			case "menu":
				return ctx.getString(R.string.menu);
		}
		for (AddonInfo ai : BuildConfig.ADDONS) {
			if (shortName(ai.className).equals(tab)) return ctx.getString(ai.addonName);
		}
		return tab;
	}

	/** "me.aap.fermata.addon.web.yt.YoutubeAddon" is "youtube". */
	public static String shortName(String item) {
		String s = item.substring(item.lastIndexOf('.') + 1);
		if (s.endsWith("Addon")) s = s.substring(0, s.length() - 5);
		return s.toLowerCase(Locale.ROOT);
	}

	private static Pref<Supplier<String[]>> getPref(int position) {
		return switch (position) {
			case POSITION_LEFT -> PREF_L;
			case POSITION_RIGHT -> PREF_R;
			default -> PREF_B;
		};
	}

	private static Collection<String> getLayout(PreferenceStore store,
																							Pref<Supplier<String[]>> prefKey) {
		AddonManager amgr = FermataApplication.get().getAddonManager();
		Set<String> names = newLinkedHashSet(BuildConfig.ADDONS.length + 5);
		String[] pref = store.getStringArrayPref(prefKey);
		CollectionUtils.addAll(names, pref);
		names.add("folders");
		names.add("favorites");
		names.add("playlists");
		names.add("assistant");
		for (AddonInfo ai : BuildConfig.ADDONS) {
			FermataAddon a = amgr.getAddon(ai.className);
			if (a instanceof FermataFragmentAddon) names.add(ai.className);
		}
		names.add("menu");
		return names;
	}

	private static String idToName(@IdRes int id) {
		if (id == R.id.folders_fragment) return "folders";
		else if (id == R.id.favorites_fragment) return "favorites";
		else if (id == R.id.playlists_fragment) return "playlists";
		else if (id == R.id.assistant_fragment) return "assistant";
		else if (id == R.id.menu) return "menu";

		AddonManager amgr = getAddonManager();
		for (AddonInfo ai : BuildConfig.ADDONS) {
			FermataAddon a = amgr.getAddon(ai.className);
			if ((a instanceof FermataFragmentAddon) && (a.getAddonId() == id)) return ai.className;
		}

		Log.e("Unknown NavBarItem id: ", id);
		return String.valueOf(id);
	}

	private static AddonManager getAddonManager() {
		return FermataApplication.get().getAddonManager();
	}
}
