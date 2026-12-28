package me.aap.fermata.ui.fragment;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static me.aap.utils.ui.UiUtils.toIntPx;

import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.view.ColorWheelView;
import me.aap.fermata.ui.view.TabColors;
import me.aap.utils.ui.view.NavBarView;

/**
 * Picks one color of one tab. The color is saved and shown on the nav bar while it's being picked,
 * so leaving the screen is all it takes to be done.
 */
public class ColorPickerFragment extends MainActivityFragment {
	private static final String TAB = "tab";
	private static final String SECONDARY = "secondary";
	private String tab = "folders";
	private boolean secondary;
	private TextView value;
	private ColorWheelView wheel;

	/** The input of this fragment: what to pick the color of. */
	static final class Target {
		final String tab;
		final boolean secondary;

		Target(String tab, boolean secondary) {
			this.tab = tab;
			this.secondary = secondary;
		}
	}

	@Override
	public int getFragmentId() {
		return R.id.color_picker_fragment;
	}

	@Override
	public CharSequence getTitle() {
		Context ctx = getContext();
		if (ctx == null) return "";
		return ctx.getString(secondary ? R.string.tab_secondary_color_title :
				R.string.tab_primary_color_title, NavBarMediator.getTabTitle(ctx, tab));
	}

	@Override
	public boolean isRootPage() {
		return false;
	}

	@Override
	public void setInput(Object input) {
		if (!(input instanceof Target t)) return;
		tab = t.tab;
		secondary = t.secondary;
		showCurrentColor();
	}

	@Override
	public void onCreate(@Nullable Bundle state) {
		super.onCreate(state);
		if (state == null) return;
		tab = state.getString(TAB, tab);
		secondary = state.getBoolean(SECONDARY);
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putString(TAB, tab);
		outState.putBoolean(SECONDARY, secondary);
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
													 @Nullable Bundle savedInstanceState) {
		Context ctx = requireContext();
		LinearLayout layout = new LinearLayout(ctx);
		layout.setOrientation(LinearLayout.VERTICAL);
		int pad = toIntPx(ctx, 10);
		layout.setPadding(pad, pad, pad, pad);

		value = new TextView(ctx);
		value.setGravity(Gravity.CENTER);
		layout.addView(value, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

		wheel = new ColorWheelView(ctx, this::pick);
		layout.addView(wheel, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f));
		return layout;
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		showCurrentColor();
	}

	@Override
	public void onDestroyView() {
		value = null;
		wheel = null;
		super.onDestroyView();
	}

	@Override
	public boolean onBackPressed() {
		super.onBackPressed();
		getActivityDelegate().showFragment(R.id.settings_fragment);
		return true;
	}

	private void showCurrentColor() {
		if (wheel == null) return;
		MainActivityDelegate.getActivityDelegate(requireContext()).onSuccess(a -> {
			if (wheel == null) return;
			int color = TabColors.get(a.getPrefs(), tab, secondary);
			showValue(color);

			if (color == TabColors.THEME) {
				NavBarView nb = a.getNavBar();
				// The thumb starts where the theme is; there is no theme color behind the icons
				color = (secondary || (nb == null)) ? 0xFFFFFFFF : nb.getThemeTint();
			}

			wheel.setColor(color);
		});
	}

	private void pick(int color) {
		MainActivityDelegate.getActivityDelegate(requireContext()).onSuccess(a -> {
			TabColors.set(a.getPrefs(), tab, secondary, color);
			showValue(color);
		});
	}

	private void showValue(int color) {
		if (value == null) return;
		if (color != TabColors.THEME) value.setText(TabColors.hex(color));
		else value.setText(secondary ? R.string.color_none : R.string.color_theme);
	}
}
