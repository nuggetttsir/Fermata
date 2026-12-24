package me.aap.fermata.ai;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * The animated voice waveform of the assistant. Draws smooth animated bars:
 * tall and fast while listening, a gentle idle breathing wave otherwise.
 * Pure View-based, no interference with playback.
 *
 * @author Fermata AI assistant
 */
public class WaveformView extends View {

	private static final int BARS = 24;
	private static final long FRAME_MS = 40;

	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final float[] levels = new float[BARS];
	private final long[] seeds = new long[BARS];
	private boolean active;
	private int color = 0xFF7C4DFF;
	private long lastFrame;
	private final Runnable tick = this::invalidateFrame;

	public WaveformView(@NonNull Context context) {
		this(context, null);
	}

	public WaveformView(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeCap(Paint.Cap.ROUND);
		paint.setColor(color);
		for (int i = 0; i < BARS; i++) seeds[i] = (long) (i * 1.7f + 1);
	}

	public void setActive(boolean active) {
		if (this.active != active) {
			this.active = active;
			invalidate();
		}
	}

	public void setColor(int color) {
		this.color = color;
		paint.setColor(color);
		invalidate();
	}

	private void invalidateFrame() {
		invalidate();
	}

	@Override
	protected void onDraw(@NonNull Canvas c) {
		super.onDraw(c);
		if (!isShown() || (getWidth() == 0)) return; // no animation off-screen
		long now = System.currentTimeMillis();
		float dt = Math.min(100, Math.max(16, now - lastFrame));
		lastFrame = now;

		int w = getWidth();
		int h = getHeight();
		if ((w <= 0) || (h <= 0)) return;

		float mid = h / 2f;
		float barW = (float) w / BARS;
		paint.setStrokeWidth(Math.max(3f, barW * 0.42f));
		float step = dt / 1000f;

		Path p = new Path();
		for (int i = 0; i < BARS; i++) {
			float target;
			if (active) {
				// lively pseudo-random speech-like motion
				float t = (now / 160f) + seeds[i];
				double v = Math.abs(Math.sin(t) * 0.55 + Math.sin(t * 2.3 + i) * 0.3 +
						Math.sin(t * 0.7 + i * 2.1) * 0.15);
				target = (float) (0.25f + v * 0.75f);
			} else {
				// slow breathing
				double v = Math.abs(Math.sin((now / 1200f) + seeds[i]));
				target = 0.12f + (float) v * 0.10f;
			}
			// smooth towards the target
			levels[i] += (target - levels[i]) * Math.min(1f, step * (active ? 12f : 4f));
			float x = barW * i + barW / 2f;
			float half = Math.max(2f, levels[i] * (h * 0.42f));
			if (i == 0) p.moveTo(x, mid - half);
			else p.moveTo(x, mid - half);
			p.lineTo(x, mid + half);
		}
		c.drawPath(p, paint);

		postOnAnimationDelayed(tick, FRAME_MS);
	}

	@Override
	protected void onDetachedFromWindow() {
		removeCallbacks(tick);
		super.onDetachedFromWindow();
	}
}
