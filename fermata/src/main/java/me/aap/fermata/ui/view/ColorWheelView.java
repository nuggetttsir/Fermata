package me.aap.fermata.ui.view;

import static me.aap.utils.ui.UiUtils.toPx;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;

import me.aap.utils.function.IntConsumer;

/**
 * A circular color picker: the angle of the wheel is the hue and the distance from the center is
 * the saturation. The bar next to it sets the brightness, without it there is no way to get black
 * or a dark color.
 */
@SuppressLint("ViewConstructor")
public class ColorWheelView extends View {
	private static final int NONE = 0;
	private static final int WHEEL = 1;
	private static final int BAR = 2;
	private final IntConsumer onPick;
	private final float[] hsv = {0f, 0f, 1f};
	private final Paint huePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint satPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final RectF bar = new RectF();
	private final float barSize;
	private final float thumbSize;
	/** The room that is left free for the floating button. */
	private final float buttonSize;
	private float centerX;
	private float centerY;
	private float radius;
	private boolean vertical;
	private int dragging = NONE;

	public ColorWheelView(Context ctx, IntConsumer onPick) {
		super(ctx);
		this.onPick = onPick;
		barSize = toPx(ctx, 28);
		thumbSize = toPx(ctx, 14);
		buttonSize = toPx(ctx, 70);
	}

	/** Shows the color, without reporting it as picked. */
	public void setColor(@ColorInt int color) {
		Color.colorToHSV(color, hsv);
		invalidate();
	}

	@Override
	protected void onSizeChanged(int w, int h, int oldw, int oldh) {
		float gap = thumbSize * 2;
		float width = w - getPaddingLeft() - getPaddingRight();
		float height = h - getPaddingTop() - getPaddingBottom();
		float diameter;
		// On a wide screen the bar is on the right of the wheel, otherwise it's under it
		vertical = width > height;

		if (vertical) {
			// The button is in the corner: keep the sides free, the height is what is scarce here
			diameter = Math.min(height - 2 * thumbSize, width - barSize - gap - 2 * buttonSize);
		} else {
			// The button is over the bottom of the screen
			height -= buttonSize;
			diameter = Math.min(width - 2 * thumbSize, height - barSize - gap - 2 * thumbSize);
		}

		radius = Math.max(diameter / 2f, 1f);

		if (vertical) {
			float left = getPaddingLeft() + (width - 2 * radius - gap - barSize) / 2f;
			centerX = left + radius;
			centerY = getPaddingTop() + height / 2f;
			float x = centerX + radius + gap;
			bar.set(x, centerY - radius, x + barSize, centerY + radius);
		} else {
			float top = getPaddingTop() + (height - 2 * radius - gap - barSize) / 2f;
			centerX = getPaddingLeft() + width / 2f;
			centerY = top + radius;
			float y = centerY + radius + gap;
			bar.set(centerX - radius, y, centerX + radius, y + barSize);
		}

		int[] hues = {Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA,
				Color.RED};
		huePaint.setShader(new SweepGradient(centerX, centerY, hues, null));
		satPaint.setShader(new RadialGradient(centerX, centerY, radius, Color.WHITE, 0x00FFFFFF,
				Shader.TileMode.CLAMP));
	}

	@Override
	protected void onDraw(@NonNull Canvas canvas) {
		canvas.drawCircle(centerX, centerY, radius, huePaint);
		canvas.drawCircle(centerX, centerY, radius, satPaint);

		int full = Color.HSVToColor(new float[]{hsv[0], hsv[1], 1f});
		barPaint.setShader(vertical ?
				new LinearGradient(0, bar.bottom, 0, bar.top, Color.BLACK, full, Shader.TileMode.CLAMP) :
				new LinearGradient(bar.left, 0, bar.right, 0, Color.BLACK, full, Shader.TileMode.CLAMP));
		canvas.drawRoundRect(bar, barSize / 2f, barSize / 2f, barPaint);

		double angle = Math.toRadians(hsv[0]);
		drawThumb(canvas, centerX + (float) Math.cos(angle) * hsv[1] * radius,
				centerY + (float) Math.sin(angle) * hsv[1] * radius);

		if (vertical) drawThumb(canvas, bar.centerX(), bar.bottom - hsv[2] * bar.height());
		else drawThumb(canvas, bar.left + hsv[2] * bar.width(), bar.centerY());
	}

	/** A dot of the selected color with a white and black ring, so that it's seen on any color. */
	private void drawThumb(Canvas canvas, float x, float y) {
		thumbPaint.setStyle(Paint.Style.FILL);
		thumbPaint.setColor(Color.HSVToColor(hsv));
		canvas.drawCircle(x, y, thumbSize, thumbPaint);
		thumbPaint.setStyle(Paint.Style.STROKE);
		thumbPaint.setStrokeWidth(thumbSize / 4f);
		thumbPaint.setColor(Color.WHITE);
		canvas.drawCircle(x, y, thumbSize, thumbPaint);
		thumbPaint.setStrokeWidth(thumbSize / 10f);
		thumbPaint.setColor(Color.BLACK);
		canvas.drawCircle(x, y, thumbSize * 1.15f, thumbPaint);
	}

	@SuppressLint("ClickableViewAccessibility")
	@Override
	public boolean onTouchEvent(MotionEvent e) {
		float x = e.getX();
		float y = e.getY();

		switch (e.getActionMasked()) {
			case MotionEvent.ACTION_DOWN:
				if (Math.hypot(x - centerX, y - centerY) <= radius + thumbSize) {
					dragging = WHEEL;
				} else if ((x >= bar.left - thumbSize) && (x <= bar.right + thumbSize) &&
						(y >= bar.top - thumbSize) && (y <= bar.bottom + thumbSize)) {
					dragging = BAR;
				} else {
					return false;
				}
				// Otherwise a drag may be taken as a swipe of the screen
				ViewParent p = getParent();
				if (p != null) p.requestDisallowInterceptTouchEvent(true);
				pick(x, y);
				return true;
			case MotionEvent.ACTION_MOVE:
				if (dragging == NONE) return false;
				pick(x, y);
				return true;
			case MotionEvent.ACTION_UP:
			case MotionEvent.ACTION_CANCEL:
				dragging = NONE;
				return true;
			default:
				return false;
		}
	}

	private void pick(float x, float y) {
		if (dragging == WHEEL) {
			float dx = x - centerX;
			float dy = y - centerY;
			hsv[0] = (float) ((Math.toDegrees(Math.atan2(dy, dx)) + 360) % 360);
			hsv[1] = Math.min(1f, (float) Math.hypot(dx, dy) / radius);
			// With no brightness every point of the wheel would give black
			if (hsv[2] < 0.1f) hsv[2] = 1f;
		} else {
			float v = vertical ? (bar.bottom - y) / bar.height() : (x - bar.left) / bar.width();
			hsv[2] = Math.max(0f, Math.min(1f, v));
		}
		invalidate();
		onPick.accept(Color.HSVToColor(hsv));
	}
}
