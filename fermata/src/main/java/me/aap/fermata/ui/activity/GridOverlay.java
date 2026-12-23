package me.aap.fermata.ui.activity;

import android.content.Context;
import android.content.Intent;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.webkit.WebView;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import me.aap.utils.log.Log;

/**
 * Hands-free screen navigation: a numbered grid or numbered tags on everything clickable.
 * Keeps listening while it is shown. Numbers are tapped with real touch events.
 */
final class GridOverlay extends View implements RecognitionListener {
        private static final Pattern SHOW_GRID = Pattern.compile("^(?:(?:show|open)(?: the)? )?grid$");
        private static final Pattern SHOW_TAGS =
                        Pattern.compile("^(?:(?:show|open)(?: the)? )?(?:numbers|tags)$");
        private static final Pattern HIDE = Pattern.compile(
                        "^(?:(?:hide|close)(?: the)?(?: grid| numbers| tags)?|stop listening)$");
        private static final Pattern NUM = Pattern.compile(
                        "^(?:(zoom(?: in)?(?: to| on)?|hold|long press|double(?: tap| click)?|tap|click|press|number) )?" +
                                        "([a-z0-9]+(?:[ -][a-z]+)?)$");
        private static final Pattern MOVE = Pattern.compile("^(scroll|swipe) (up|down|left|right)$");
        private static final String[] ONES = {"zero", "one", "two", "three", "four", "five", "six",
                        "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen",
                        "sixteen", "seventeen", "eighteen", "nineteen"};
        private static final String[] TENS = {"twenty", "thirty", "forty", "fifty", "sixty", "seventy",
                        "eighty", "ninety"};
        private static final String TAGS_JS = "(function(){var r=[],w=innerWidth,h=innerHeight;" +
                        "document.querySelectorAll('a[href],button,input,select,textarea,summary,video," +
                        "[role=button],[role=link],[role=tab],[role=menuitem],[onclick]').forEach(function(e){" +
                        "var b=e.getBoundingClientRect(),x=b.left+b.width/2,y=b.top+b.height/2;" +
                        "if(b.width<4||b.height<4||x<0||y<0||x>=w||y>=h)return;" +
                        "var t=document.elementFromPoint(x,y);if(!t||!(e.contains(t)||t.contains(e)))return;" +
                        "r.push([x/w,y/h]);});return r;})()";

        private final MainActivityDelegate activity;
        private final ViewGroup root;
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean negative;
        private final List<RectF> zoom = new ArrayList<>();
        private final List<float[]> tags = new ArrayList<>();
        private final float dp;
        private SpeechRecognizer recognizer;
        private Intent intent;
        private String status = "Listening";
        private boolean tagMode;
        private boolean closed;
        private int density = 1;
        private int errors;
        private int generation;

        GridOverlay(MainActivityDelegate activity, Context ctx, ViewGroup root) {
                super(ctx);
                this.activity = activity;
                this.root = root;
                dp = getResources().getDisplayMetrics().density;
                line.setColor(0xFFFFFFFF);
                line.setStrokeWidth(dp);
                text.setTextAlign(Paint.Align.CENTER);
                text.setTypeface(Typeface.DEFAULT_BOLD);
                rim.setTextAlign(Paint.Align.CENTER);
                rim.setTypeface(Typeface.DEFAULT_BOLD);
                // Android 10+ renders the numbers as a camera negative: white glyphs blended
                // with DIFFERENCE invert whatever is drawn behind them.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        negative = true;
                        text.setBlendMode(BlendMode.DIFFERENCE);
                        text.setColor(0xFFFFFFFF);
                } else {
                        negative = false;
                        text.setColor(0xFFFF6700);
                }
                setElevation(1000 * dp);
        }

        private static String clean(String s) {
                return s.toLowerCase(Locale.ROOT).trim().replaceAll("[.!?,]+$", "").replaceAll("\\s+", " ");
        }

        /** True if one of the recognized variants asks to open the grid or the tags. */
        static boolean isOpenCommand(List<String> results) {
                for (String s : results) {
                        String c = clean(s);
                        if (SHOW_GRID.matcher(c).matches() || SHOW_TAGS.matcher(c).matches()) return true;
                }
                return false;
        }

        void open(List<String> results, String lang) {
                root.addView(this, new ViewGroup.LayoutParams(-1, -1));
                intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
                recognizer = SpeechRecognizer.createSpeechRecognizer(getContext());
                recognizer.setRecognitionListener(this);
                handle(results);
                listen(400);
        }

        void close() {
                if (closed) return;
                closed = true;
                if (recognizer != null) recognizer.destroy();
                root.removeView(this);
                // The microphone is free: the wake word ("hey") listens again
                activity.gridClosed();
        }

        private void handle(List<String> results) {
                for (String s : results) {
                        if (run(clean(s))) {
                                status = s;
                                invalidate();
                                return;
                        }
                }
                if (!results.isEmpty()) status = "? " + results.get(0);
                invalidate();
        }

        private boolean run(String c) {
                if (HIDE.matcher(c).matches()) {
                        close();
                } else if (SHOW_GRID.matcher(c).matches()) {
                        tagMode = false;
                        zoom.clear();
                } else if (SHOW_TAGS.matcher(c).matches()) {
                        tagMode = true;
                        refreshTags(350);
                } else if (c.equals("finer grid")) {
                        density = Math.min(2, density + 1);
                        zoom.clear();
                } else if (c.equals("bigger grid")) {
                        density = Math.max(0, density - 1);
                        zoom.clear();
                } else if (c.equals("back") && !zoom.isEmpty()) {
                        zoom.remove(zoom.size() - 1);
                } else {
                        Matcher m = MOVE.matcher(c);
                        if (m.matches()) {
                                move(m.group(1).equals("scroll"), m.group(2));
                                return true;
                        }
                        m = NUM.matcher(c);
                        if (!m.matches()) {
                                if (!activity.runGlobalVoiceCommand(c)) return false;
                                if (tagMode) refreshTags(1500);
                                return true;
                        }
                        int n = number(m.group(2));
                        return (n > 0) && select(m.group(1), n);
                }
                return true;
        }

        private static int number(String s) {
                if (s.matches("\\d{1,3}")) return Integer.parseInt(s);
                // Common mishearings of short numbers
                if (s.equals("won")) return 1;
                if (s.equals("to") || s.equals("too")) return 2;
                if (s.equals("for")) return 4;
                if (s.equals("ate")) return 8;
                String[] w = s.split("[ -]");
                for (int i = 0; i < TENS.length; i++) {
                        if (!w[0].equals(TENS[i])) continue;
                        if (w.length == 1) return 20 + i * 10;
                        int one = number(w[1]);
                        return ((one > 0) && (one < 10)) ? 20 + i * 10 + one : -1;
                }
                for (int i = 0; i < ONES.length; i++) {
                        if (s.equals(ONES[i])) return i;
                }
                return -1;
        }

        private boolean select(String action, int n) {
                float x, y;
                RectF cell = null;
                if (tagMode) {
                        if (n > tags.size()) return false;
                        x = tags.get(n - 1)[0];
                        y = tags.get(n - 1)[1];
                } else {
                        List<RectF> cells = cells();
                        if (n > cells.size()) return false;
                        cell = cells.get(n - 1);
                        x = cell.centerX();
                        y = cell.centerY();
                }
                if ((action != null) && action.startsWith("zoom")) {
                        if ((cell == null) || (zoom.size() >= 2)) return false;
                        zoom.add(cell);
                        return true;
                }

                if ((action != null) && action.startsWith("double")) {
                        touch(x, y, x, y, 50);
                        postDelayed(() -> touch(x, y, x, y, 50), 130);
                } else if ((action != null) && (action.equals("hold") || action.equals("long press"))) {
                        touch(x, y, x, y, ViewConfiguration.getLongPressTimeout() + 200);
                } else {
                        touch(x, y, x, y, 60);
                }
                zoom.clear();
                if (tagMode) refreshTags(1500);
                return true;
        }

        private void move(boolean scroll, String dir) {
                float w = root.getWidth(), h = root.getHeight();
                int dx = dir.equals("left") ? -1 : dir.equals("right") ? 1 : 0;
                int dy = dir.equals("up") ? -1 : dir.equals("down") ? 1 : 0;
                // Scrolling moves the finger opposite to the direction you want to see
                if (scroll) {
                        dx = -dx;
                        dy = -dy;
                }
                float x = w / 2, y = h / 2, ox = dx * w * 0.25f, oy = dy * h * 0.25f;
                touch(x - ox, y - oy, x + ox, y + oy, 300);
                if (tagMode) refreshTags(1200);
        }

        /** A finger touch from one point to another. This view doesn't consume touches. */
        private void touch(float x1, float y1, float x2, float y2, long duration) {
                long down = SystemClock.uptimeMillis();
                send(down, MotionEvent.ACTION_DOWN, x1, y1);
                boolean moving = (x1 != x2) || (y1 != y2);
                for (int i = 1; moving && (i < 10); i++) {
                        float f = i / 10f;
                        postDelayed(() -> send(down, MotionEvent.ACTION_MOVE, x1 + (x2 - x1) * f,
                                        y1 + (y2 - y1) * f), duration * i / 10);
                }
                postDelayed(() -> send(down, MotionEvent.ACTION_UP, x2, y2), duration);
        }

        private void send(long down, int action, float x, float y) {
                MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
                e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                root.dispatchTouchEvent(e);
                e.recycle();
        }

        private List<RectF> cells() {
                List<RectF> list = new ArrayList<>();
                RectF area = zoom.isEmpty() ? new RectF(0, 0, getWidth(), getHeight()) : zoom.get(zoom.size() - 1);
                int cols = 3, rows = 3;
                if (zoom.isEmpty()) {
                        int big = new int[]{4, 6, 8}[density], small = new int[]{3, 4, 6}[density];
                        cols = (getWidth() > getHeight()) ? big : small;
                        rows = (getWidth() > getHeight()) ? small : big;
                }
                float w = area.width() / cols, h = area.height() / rows;
                for (int r = 0; r < rows; r++) {
                        for (int c = 0; c < cols; c++) {
                                float x = area.left + c * w, y = area.top + r * h;
                                list.add(new RectF(x, y, x + w, y + h));
                        }
                }
                return list;
        }

        private void refreshTags(long delay) {
                int gen = ++generation;
                tags.clear();
                invalidate();
                postDelayed(() -> {
                        if (closed || (gen != generation)) return;
                        tags.clear();
                        collect(root, gen);
                        invalidate();
                }, delay);
        }

        private void collect(View v, int gen) {
                Rect r = new Rect();
                if ((v == this) || !v.isShown() || !v.getGlobalVisibleRect(r)) return;
                int[] loc = new int[2];
                v.getLocationInWindow(loc);
                if (v instanceof WebView web) {
                        web.evaluateJavascript(TAGS_JS, json -> {
                                if (closed || (gen != generation)) return;
                                try {
                                        JSONArray a = new JSONArray(json);
                                        for (int i = 0; i < a.length(); i++) {
                                                JSONArray p = a.getJSONArray(i);
                                                tags.add(new float[]{loc[0] + (float) p.getDouble(0) * web.getWidth(),
                                                                loc[1] + (float) p.getDouble(1) * web.getHeight()});
                                        }
                                        invalidate();
                                } catch (Exception ex) {
                                        Log.e(ex, "Failed to tag the web page");
                                }
                        });
                        return;
                }
                if (v.isClickable() && v.isEnabled()) {
                        float x = loc[0] + v.getWidth() / 2f, y = loc[1] + v.getHeight() / 2f;
                        boolean container = (v instanceof ViewGroup g) && (g.getChildCount() > 0) &&
                                        (v.getHeight() > root.getHeight() / 2);
                        if (!container && (x >= 0) && (y >= 0) && (x < root.getWidth()) && (y < root.getHeight())) {
                                tags.add(new float[]{x, y});
                        }
                }
                if (v instanceof ViewGroup g) {
                        for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), gen);
                }
        }

        @Override
        protected void onDraw(Canvas canvas) {
                if (tagMode) {
                        for (int i = 0; i < tags.size(); i++) {
                                label(canvas, String.valueOf(i + 1), tags.get(i)[0], tags.get(i)[1], 28 * dp);
                        }
                } else {
                        List<RectF> cells = cells();
                        line.setStyle(Paint.Style.STROKE);
                        for (RectF c : cells) canvas.drawRect(c, line);
                        for (int i = 0; i < cells.size(); i++) {
                                RectF c = cells.get(i);
                                float size = Math.max(16 * dp, Math.min(40 * dp, c.height() / 2.5f));
                                label(canvas, String.valueOf(i + 1), c.centerX(), c.centerY(), size);
                        }
                }
                text.setTextAlign(Paint.Align.LEFT);
                label(canvas, "\u25CF " + status, 8 * dp, getHeight() - 14 * dp, 16 * dp);
                text.setTextAlign(Paint.Align.CENTER);
        }

        /** Camera-negative glyphs (like filter: invert): white glyphs blended with DIFFERENCE
         * invert the pixels behind them, so they stay visible on any background. A thin black
         * rim keeps the digits readable on mid-grey backgrounds, where an invert of grey is
         * still grey. Android 9 and older falls back to neon orange glyphs. */
        private void label(Canvas canvas, String s, float x, float y, float size) {
                text.setTextSize(size);
                float base = y + size * 0.35f;
                if (negative) {
                        rim.setTextSize(size);
                        rim.setStyle(Paint.Style.STROKE);
                        rim.setStrokeWidth(Math.max(2 * dp, size * 0.09f));
                        rim.setColor(0xB3000000);
                        canvas.drawText(s, x, base, rim);
                        canvas.drawText(s, x, base, text);
                } else {
                        text.setStyle(Paint.Style.STROKE);
                        text.setStrokeWidth(1.6f * dp);
                        text.setColor(0xFF000000);
                        canvas.drawText(s, x, base, text);
                        text.setStyle(Paint.Style.FILL);
                        text.setColor(0xFFFF6700);
                        canvas.drawText(s, x, base, text);
                }
        }

        private void listen(long delay) {
                postDelayed(() -> {
                        if (closed) return;
                        try {
                                recognizer.cancel();
                                recognizer.startListening(intent);
                        } catch (Exception ex) {
                                Log.e(ex, "Failed to restart speech recognition");
                                close();
                        }
                }, delay);
        }

        @Override
        public void onResults(Bundle b) {
                if (closed) return;
                errors = 0;
                List<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (r != null) handle(r);
                if (!closed) listen(150);
        }

        @Override
        public void onError(int error) {
                if (closed) return;
                boolean silence = (error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) ||
                                (error == SpeechRecognizer.ERROR_NO_MATCH);
                if ((error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) || (!silence && (++errors > 8))) {
                        Log.e("Speech recognition failed with error code ", error);
                        close();
                } else {
                        listen(silence ? 150 : 800);
                }
        }

        @Override
        protected void onDetachedFromWindow() {
                super.onDetachedFromWindow();
                if (!closed) {
                        closed = true;
                        if (recognizer != null) recognizer.destroy();
                }
        }

        @Override
        public void onReadyForSpeech(Bundle params) {
        }

        @Override
        public void onBeginningOfSpeech() {
        }

        @Override
        public void onRmsChanged(float rmsdB) {
        }

        @Override
        public void onBufferReceived(byte[] buffer) {
        }

        @Override
        public void onEndOfSpeech() {
        }

        @Override
        public void onPartialResults(Bundle partialResults) {
        }

        @Override
        public void onEvent(int eventType, Bundle params) {
        }
}
