package me.aap.fermata.ui.view;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.LayoutRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatSeekBar;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.constraintlayout.widget.ConstraintSet;

import me.aap.fermata.R;

/**
 * @author Andrey Pavlenko
 */
public class ControlPanelSeekView extends AppCompatSeekBar {
	private ConstraintSet constraints;
	private ConstraintSet constraintsNoSeek;

	public ControlPanelSeekView(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	public ControlPanelSeekView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
	}

	@Override
	public void setEnabled(boolean enabled) {
		if (isEnabled() == enabled) return;

		ControlPanelView p = getPanel();
		if (enabled) {
			if (constraints == null) constraints = load(R.layout.control_panel_view);
			constraints.applyTo(p);
		} else {
			if (constraintsNoSeek == null) constraintsNoSeek = load(R.layout.control_panel_view2);
			constraintsNoSeek.applyTo(p);
		}

		// The layouts have the standard buttons: put the user's ones back
		p.arrangeButtons(enabled);
		super.setEnabled(enabled);
		p.computeSize();
	}

	private ConstraintSet load(@LayoutRes int layout) {
		Context ctx = getContext();
		ConstraintLayout l = new ConstraintLayout(ctx);
		inflate(ctx, layout, l);
		ConstraintSet cs = new ConstraintSet();
		cs.clone(l);
		return cs;
	}

	private ControlPanelView getPanel() {
		return (ControlPanelView) getParent();
	}
}
