package me.aap.fermata.addon.web;

import static android.content.res.Configuration.UI_MODE_NIGHT_MASK;
import static android.content.res.Configuration.UI_MODE_NIGHT_YES;
import static android.os.Build.VERSION;
import static android.os.Build.VERSION_CODES;
import static android.view.MotionEvent.ACTION_DOWN;
import static android.view.MotionEvent.ACTION_UP;
import static androidx.webkit.WebViewFeature.ALGORITHMIC_DARKENING;
import static androidx.webkit.WebViewFeature.FORCE_DARK;
import static androidx.webkit.WebViewFeature.FORCE_DARK_STRATEGY;
import static java.util.Objects.requireNonNull;
import static me.aap.fermata.media.pref.MediaPrefs.MEDIA_ENG_YT;
import static me.aap.fermata.addon.web.FermataJsInterface.JS_EDIT;
import static me.aap.fermata.addon.web.FermataJsInterface.JS_EVENT;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.os.SystemClock;
import android.text.Editable;
import android.util.AttributeSet;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.webkit.ScriptHandler;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.action.Key;
import me.aap.fermata.action.KeyEventHandler;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.ui.activity.FermataActivity;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.MainActivityListener;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.text.SharedTextBuilder;
import me.aap.utils.ui.UiUtils;
import me.aap.utils.ui.fragment.ActivityFragment;
import me.aap.utils.ui.view.TextChangedListener;
import me.aap.utils.ui.view.ToolBarView;

/**
 * @author Andrey Pavlenko
 */
public class FermataWebView extends WebView
		implements TextChangedListener, TextView.OnEditorActionListener, PreferenceStore.Listener,
		MainActivityListener {
	// The web browser tabs (not YouTube), to pause their audio when YouTube starts playing
	private static final Set<FermataWebView> browsers =
			Collections.newSetFromMap(new WeakHashMap<>());
	private final boolean isCar;
	private WebBrowserAddon addon;
	private FermataWebClient webClient;
	private FermataChromeClient chrome;
	private boolean keyNavigation;
	private volatile boolean adBlockOn;
	private volatile long lastTrustedTap = -100_000;
	private volatile long lastTouch = -100_000;
	private ScriptHandler adBlockScript;
	private ScriptHandler webAudioScript;
	// Per frame of the page: 1 - playing, 0 - not playing
	private final Map<String, Integer> audioFrames = new HashMap<>();

	public FermataWebView(Context context) {
		this(context, null);
	}

	public FermataWebView(Context context, AttributeSet attrs) {
		super(context, attrs);
		isCar = BuildConfig.AUTO && MainActivityDelegate.get(context).isCarActivityNotMirror();
	}

	public FermataWebView(Context context, AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		isCar = BuildConfig.AUTO && MainActivityDelegate.get(context).isCarActivityNotMirror();
	}

	@SuppressLint("SetJavaScriptEnabled")
	public void init(WebBrowserAddon addon, FermataWebClient webClient,
									 FermataChromeClient chromeClient) {
		this.addon = addon;
		this.webClient = webClient;
		setWebViewClient(webClient);
		setWebChromeClient(chromeClient);
		WebSettings s = getSettings();
		s.setSupportZoom(true);
		s.setBuiltInZoomControls(true);
		s.setDisplayZoomControls(false);
		s.setDatabaseEnabled(true);
		s.setDomStorageEnabled(true);
		s.setAllowFileAccess(true);
		s.setLoadWithOverviewMode(true);
		s.setJavaScriptEnabled(true);
		s.setMediaPlaybackRequiresUserGesture(false);
		// The web browser tab never lets a page open windows by itself (pop-ups); a window that the user
		// asks for with a tap is handled in FermataChromeClient.onCreateWindow()
		s.setJavaScriptCanOpenWindowsAutomatically(!isPlainBrowser());
		s.setSupportMultipleWindows(isPlainBrowser());

		addJavascriptInterface(createJsInterface(), FermataJsInterface.NAME);
		if (webClient.adBlockSupported) addJavascriptInterface(new AdBlockJs(this), "FermataAdBlock");
		if (isPlainBrowser()) {
			synchronized (browsers) {
				browsers.add(this);
			}
			addJavascriptInterface(new WebAudioJs(this), WebAudioScript.JS_INTERFACE);
			if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
				webAudioScript = WebViewCompat.addDocumentStartJavaScript(this, WebAudioScript.SCRIPT,
						Collections.singleton("*"));
			}
		}
		CookieManager.getInstance().setAcceptThirdPartyCookies(this, true);

		addon.getPreferenceStore().addBroadcastListener(this);
		getActivity().onSuccess(a -> a.addBroadcastListener(this));

		setDesktopMode(addon, false);
		setForceDark(addon, false);
		updateAdBlock(false);
	}

	/** The web browser tab, as opposed to its subclasses (YouTube has its own media engine). */
	private boolean isPlainBrowser() {
		return getClass() == FermataWebView.class;
	}

	/** Tells whether the page plays audio/video. Used only to report it to the system. */
	@Keep
	static final class WebAudioJs {
		private final FermataWebView view;

		WebAudioJs(FermataWebView view) {
			this.view = view;
		}

		@Keep
		@SuppressWarnings("unused")
		@JavascriptInterface
		public void state(String frame, int state) {
			view.post(() -> view.webAudioState(frame, state));
		}
	}

	private void webAudioState(String frame, int state) {
		if (state < 0) audioFrames.remove(frame);
		else audioFrames.put(frame, state);
		reportWebAudio();
	}

	private void reportWebAudio() {
		boolean playing = audioFrames.containsValue(1);
		getActivity().onSuccess(a -> {
			MediaSessionCallback cb = a.getMediaSessionCallback();
			// A page that had to give way to YouTube isn't playing any more, don't report it as playing
			if (playing && yieldToYoutube(cb)) return;
			cb.setWebAudioPlaying(playing, FermataWebView::pauseWebAudio);
		});
	}

	/**
	 * The web browser tab and YouTube must not play at the same time: only one of them can own the
	 * audio (and so the volume control). The one that started last wins, unless the page in the
	 * browser tab started by itself while the tab isn't shown: the YouTube video that the user is
	 * watching keeps the audio then.
	 *
	 * @return true if this page was paused in favour of YouTube
	 */
	private boolean yieldToYoutube(MediaSessionCallback cb) {
		MediaEngine eng = cb.getEngine();
		if ((eng == null) || (eng.getId() != MEDIA_ENG_YT) || !cb.isPlaying()) return false;

		if (isShown()) {
			// The user started this page: it takes the audio over from YouTube
			cb.onPause();
			return false;
		}

		pauseAudio();
		return true;
	}

	/** Pauses the audio/video playing in the web browser tabs, e.g. when YouTube starts playing. */
	public static void pauseWebAudio() {
		List<FermataWebView> views;
		synchronized (browsers) {
			views = new ArrayList<>(browsers);
		}
		for (FermataWebView v : views) v.pauseAudio();
	}

	private void pauseAudio() {
		post(() -> {
			if (!audioFrames.containsValue(1)) return;
			evaluateJavascript("if (window.__fermataPauseAudio) window.__fermataPauseAudio();", null);
		});
	}

	/** A new page is being loaded: whatever the previous one played is gone. */
	void webAudioPageStarted() {
		if (!isPlainBrowser() || audioFrames.isEmpty()) return;
		audioFrames.clear();
		reportWebAudio();
	}

	/** Fallback for WebViews without document-start scripts. */
	void injectWebAudioScriptIfNeeded() {
		if (!isPlainBrowser() || (webAudioScript != null)) return;
		if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return;
		evaluateJavascript(WebAudioScript.SCRIPT, null);
	}

	@Override
	protected void onDetachedFromWindow() {
		super.onDetachedFromWindow();
		webAudioPageStarted();
	}

	public boolean isAdBlockOn() {
		return adBlockOn;
	}

	/** The user really tapped a link (or submitted a form) within the last few seconds. */
	/** The user touched this page within the last few seconds (used to tell pop-ups from requests). */
	boolean hasRecentTouch() {
		return SystemClock.uptimeMillis() - lastTouch < 8000;
	}

	/** The next navigation is the user's, e.g. a link tapped by a voice command. */
	void markTrustedTap() {
		lastTrustedTap = SystemClock.uptimeMillis();
	}

	void voiceControl() {
		WebVoice.control(this);
	}

	void dictate() {
		WebVoice.dictate(this);
	}

	boolean hasRecentTrustedTap() {
		return SystemClock.uptimeMillis() - lastTrustedTap < 3000;
	}

	/** Called by the injected script, only for real, non-scripted taps on links. */
	@Keep
	static final class AdBlockJs {
		private final FermataWebView view;

		AdBlockJs(FermataWebView view) {
			this.view = view;
		}

		@Keep
		@SuppressWarnings("unused")
		@JavascriptInterface
		public void tap(String href) {
			view.lastTrustedTap = SystemClock.uptimeMillis();
		}
	}

	/** Turns the ad blocker on/off according to the preference (web browser only, not YouTube). */
	private void updateAdBlock(boolean reload) {
		// The ad blocker of the web browser tab follows the "Block ads and pop-ups" preference
		boolean on = (webClient != null) && webClient.adBlockSupported && getAddon().isAdBlock();
		if (on == adBlockOn) return;
		adBlockOn = on;

		if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
			if (on) {
				adBlockScript = WebViewCompat.addDocumentStartJavaScript(this, AdBlocker.SCRIPT,
						Collections.singleton("*"));
			} else if (adBlockScript != null) {
				adBlockScript.remove();
				adBlockScript = null;
			}
		}

		if (reload) reload();
	}

	/** Fallback for WebViews without document-start scripts: inject as early as possible. */
	void injectAdBlockScriptIfNeeded() {
		if (adBlockScript != null) return;
		if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return;
		evaluateJavascript(AdBlocker.SCRIPT, null);
	}

	@Override
	protected void onWindowVisibilityChanged(int visibility) {
		if (!BuildConfig.AUTO) super.onWindowVisibilityChanged(visibility);
		else if (visibility != View.GONE) super.onWindowVisibilityChanged(View.VISIBLE);
	}

	@Override
	public void onPreferenceChanged(PreferenceStore store, List<PreferenceStore.Pref<?>> prefs) {
		WebBrowserAddon a = getAddon();
		if (a == null) return;

		if (prefs.contains(a.getDesktopVersionPref())) {
			setDesktopMode(a, true);
		} else if (prefs.contains(a.getUserAgentPref())) {
			UserAgent.ua = null;
			setDesktopMode(a, true);
		} else if (prefs.contains(a.getUserAgentDesktopPref())) {
			UserAgent.uaDesktop = null;
			setDesktopMode(a, true);
		} else if (prefs.contains(a.getForceDarkPref())) {
			setForceDark(addon, true);
		} else if (prefs.contains(a.getAdBlockPref())) {
			updateAdBlock(true);
		}
	}

	@Override
	public void onActivityEvent(MainActivityDelegate a, long e) {
		if (handleActivityDestroyEvent(a, e)) {
			getAddon().getPreferenceStore().removeBroadcastListener(this);
		}
	}

	@Override
	protected void onConfigurationChanged(Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
		FermataChromeClient c = getWebChromeClient();
		if ((c != null) && c.isFullScreen()) getActivity().onSuccess(a -> c.setFullScreen(a, true));
	}

	private void setDesktopMode(WebBrowserAddon a, boolean reload) {
		if (getClass() != FermataWebView.class) return;

		WebSettings s = getSettings();
		boolean v = a.getPreferenceStore().getBooleanPref(a.getDesktopVersionPref());
		String ua = v ? UserAgent.getUaDesktop(s, a) : UserAgent.getUa(s, a);
		s.setUseWideViewPort(v);

		try {
			Log.d("Setting User-Agent to " + ua);
			s.setUserAgentString(ua);
		} catch (Exception ex) {
			Log.e(ex, "Invalid User-Agent: ", ua);
			String msg = ex.getLocalizedMessage();
			if (msg == null) msg = "Invalid User-Agent: " + ua;
			UiUtils.showAlert(getContext(), msg);
		}

		if (reload) reload();
	}

	@SuppressWarnings("deprecation")
	private void setForceDark(WebBrowserAddon a, boolean reload) {
		if ((VERSION.SDK_INT >= VERSION_CODES.TIRAMISU) &&
				(WebViewFeature.isFeatureSupported(ALGORITHMIC_DARKENING))) {
			boolean dark = a.isForceDark() || (isDarkPhoneTheme() && a.isAutoDark());
			WebSettingsCompat.setAlgorithmicDarkeningAllowed(getSettings(), dark);
			if (reload) reload();
		} else if (WebViewFeature.isFeatureSupported(FORCE_DARK)) {
			int force;
			int strategy;
			if (a.isForceDark() || (isDarkPhoneTheme() && a.isAutoDark())) {
				force = WebSettingsCompat.FORCE_DARK_ON;
				strategy = WebSettingsCompat.DARK_STRATEGY_PREFER_WEB_THEME_OVER_USER_AGENT_DARKENING;
			} else {
				force = WebSettingsCompat.FORCE_DARK_OFF;
				strategy = WebSettingsCompat.DARK_STRATEGY_WEB_THEME_DARKENING_ONLY;
			}
			WebSettingsCompat.setForceDark(getSettings(), force);
			if (WebViewFeature.isFeatureSupported(FORCE_DARK_STRATEGY))
				WebSettingsCompat.setForceDarkStrategy(getSettings(), strategy);
			if (reload) reload();
		}
	}

	private boolean isDarkPhoneTheme() {
		int mode = getResources().getConfiguration().uiMode;
		return (mode & UI_MODE_NIGHT_MASK) == UI_MODE_NIGHT_YES;
	}

	protected FermataJsInterface createJsInterface() {
		return new FermataJsInterface(this);
	}

	protected boolean isCar() {
		return BuildConfig.AUTO && isCar;
	}

	public WebBrowserAddon getAddon() {
		return addon;
	}

	@NonNull
	@Override
	public FermataWebClient getWebViewClient() {
		return webClient;
	}

	public void setWebChromeClient(FermataChromeClient chrome) {
		this.chrome = chrome;
		super.setWebChromeClient(chrome);
	}

	@Nullable
	@Override
	public FermataChromeClient getWebChromeClient() {
		return chrome;
	}

	protected void urlChanged(String url) {
	}

	protected void pageLoaded(String uri) {
		addFocusHighlight();
		WebVoice.injectDictation(this);
		if (isPlainBrowser()) WebVoice.injectButton(this);
		injectWebAudioScriptIfNeeded();
		getAddon().setLastUrl(uri);
		getActivity().onSuccess(a -> {
			ActivityFragment f = a.getActiveFragment();
			if (f == null) return;

			ToolBarView.Mediator m = f.getToolBarMediator();

			if (m instanceof WebToolBarMediator wm) {
				ToolBarView tb = a.getToolBar();
				wm.setAddress(tb, uri);
				wm.setButtonsVisibility(tb, canGoBack(), canGoForward());
			}

			CookieManager.getInstance().flush();
		});
	}

	@Override
	public boolean dispatchKeyEvent(KeyEvent event) {
		if ((event.getAction() == KeyEvent.ACTION_DOWN) && isNavigationKey(event.getKeyCode())) {
			onKeyNavigation();
		}

		// The page would otherwise swallow the button that activates voice control
		Key k = Key.get(event.getKeyCode());
		MainActivityDelegate a = getActivity().peek();
		if ((a != null) && (k != null) && k.isVoiceButton()) {
			return KeyEventHandler.handleKeyEvent(a, event,
					(code, e) -> FermataWebView.super.dispatchKeyEvent(e));
		}

		return super.dispatchKeyEvent(event);
	}

	@Override
	public boolean dispatchGenericMotionEvent(MotionEvent event) {
		// Some rotary controllers turn as scroll events rather than keys
		if ((event.getAction() == MotionEvent.ACTION_SCROLL) &&
				event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
			onKeyNavigation();
		}
		return super.dispatchGenericMotionEvent(event);
	}

	private static boolean isNavigationKey(int code) {
		return switch (code) {
			case KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
					KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_TAB,
					KeyEvent.KEYCODE_NAVIGATE_NEXT, KeyEvent.KEYCODE_NAVIGATE_PREVIOUS -> true;
			default -> false;
		};
	}

	// The highlight is for key navigation (D-pad, rotary controller): add it on the first such input.
	// It then stays for this view's lifetime, as the same controller keeps being used.
	private void onKeyNavigation() {
		if (keyNavigation) return;
		keyNavigation = true;
		addFocusHighlight();
	}

	protected void addFocusHighlight() {
		if (!keyNavigation) return;
		evaluateJavascript("""
				(function() {
				  if (document.getElementById('fermata-focus')) return;
				  var style = document.createElement('style');
				  style.id = 'fermata-focus';
				  style.textContent = ':focus-visible {outline: 2px solid blue !important; border-radius: 5px;}';
				  (document.head || document.documentElement).appendChild(style);
				})()""", null);
	}

	/**
	 * The web browser tab: a page may only go full screen as a result of a tap, but here it's a button or
	 * a voice command. So a transparent layer is put over the page, the tap on it is sent to the page
	 * (it's a real touch, so the page accepts it as the user's) and the click on the layer starts the
	 * full screen of the video, or of the whole page if there is no video.
	 */
	private static final String FULLSCREEN_JS = """
			(function () {
			  var all = document.querySelectorAll('video'), v = null, best = -1;
			  for (var i = 0; i < all.length; i++) {
			    var r = all[i].getBoundingClientRect();
			    var s = (all[i].paused ? 0 : 1e9) + r.width * r.height;
			    if (s > best) { best = s; v = all[i]; }
			  }
			  var target = v || document.documentElement;
			  var old = document.getElementById('__fermataFsTap');
			  if (old) old.remove();
			  var o = document.createElement('div');
			  o.id = '__fermataFsTap';
			  o.style.cssText = 'position:fixed;left:0;top:0;width:100%;height:100%;' +
			    'z-index:2147483647;background:transparent;';
			  o.addEventListener('click', function (e) {
			    e.preventDefault();
			    e.stopPropagation();
			    o.remove();
			    var f = target.requestFullscreen || target.webkitRequestFullscreen;
			    if (!f) return;
			    try {
			      var p = f.call(target);
			      if (p && p.catch) p.catch(function () {});
			    } catch (err) {}
			  }, true);
			  (document.body || document.documentElement).appendChild(o);
			  setTimeout(function () { o.remove(); }, 3000);
			})();
			""";

	protected boolean requestFullScreen() {
		if (!isPlainBrowser()) return false;
		evaluateJavascript(FULLSCREEN_JS, null);
		postDelayed(this::tapForFullScreen, 200); // let the layer appear
		postDelayed(() -> {
			FermataChromeClient c = getWebChromeClient();
			if ((c == null) || c.isFullScreen()) return;
			c.cancelFullScreenRequest();
			WebVoice.say(this, "Couldn't enter full screen");
		}, 2500);
		return true;
	}

	protected void tapForFullScreen() {
		float x = getWidth() / 2f;
		float y = getHeight() / 2f;
		long t = SystemClock.uptimeMillis();
		MotionEvent down = MotionEvent.obtain(t, t, ACTION_DOWN, x, y, 0);
		down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
		dispatchTouchEvent(down);
		down.recycle();
		postDelayed(() -> {
			long t2 = SystemClock.uptimeMillis();
			MotionEvent up = MotionEvent.obtain(t2, t2, ACTION_UP, x, y, 0);
			up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
			dispatchTouchEvent(up);
			up.recycle();
		}, 60);
	}

	@SuppressLint("ClickableViewAccessibility")
	@Override
	public boolean onTouchEvent(MotionEvent event) {
		lastTouch = SystemClock.uptimeMillis();
		if (isCar()) {
			if (event.getAction() == ACTION_UP) checkTextInput();
		}
		return super.onTouchEvent(event);
	}

	private void checkTextInput() {
		if (!BuildConfig.AUTO || isKeyboardActive()) return;

		Log.d("checkTextInput");
		loadUrl("javascript:\n" + "function checkInput() {\n" + "  var e =  document.activeElement;" +
				"\n" + "  if (e == null) return;\n" +
				"  if (window.__fermataDict && (Date.now() - window.__fermataDict.lastMic < 1500)) return;\n" +
				"  if (e instanceof HTMLInputElement) {\n" + "    " +
				JS_EVENT + '(' + JS_EDIT + ", e.value);\n" +
				"  } else if(e.getAttribute('contenteditable') == 'true') {\n" + "    " + JS_EVENT + '(' +
				JS_EDIT + ", e.innerText);\n" + "  }\n" + "}\n" + "setTimeout(checkInput, 500);");
	}

	private void setTextInput(CharSequence text) {
		if (!BuildConfig.AUTO) return;

		Log.d(text);
		loadUrl(
				"javascript:\n" + "var e =  document.activeElement;\n" + "var text = '" + text + "';\n" +
						"if (e.isContentEditable) e.innerText = text;\n" + "else e.value = text;\n" +
						"e.dispatchEvent(new KeyboardEvent('keydown', { bubbles: true }));\n" +
						"e.dispatchEvent(new KeyboardEvent('keypress', { bubbles: true }));\n" +
						"e.dispatchEvent(new InputEvent('input', { bubbles: true, data: text, inputType: " +
						"'insertText' }));\n" +
						"e.dispatchEvent(new KeyboardEvent('keyup', { bubbles: true }));\n" +
						"e.dispatchEvent(new Event('change', { bubbles: true }));");
	}


	protected void submitForm() {
		if (!BuildConfig.AUTO) return;
		loadUrl("""
				javascript:
				var ae = document.activeElement;
				if (ae.form != null) {
				  ae.form.submit();
				} else {
				  var e = new KeyboardEvent('keydown',
				  { code: 'Enter', key: 'Enter', keyCode: 13, view: window, bubbles: true });
				  ae.dispatchEvent(e);
				  e = new KeyboardEvent('keyup',
				  { code: 'Enter', key: 'Enter', keyCode: 13, view: window, bubbles: true });
				  ae.dispatchEvent(e);
				}""");
	}

	public void showKeyboard(String text) {
		if (!BuildConfig.AUTO) return;

		getActivity().onSuccess(a -> {
			EditText et = a.getAppActivity().startInput(this);
			if (et == null) return;

			if (text != null) {
				et.setText(text);
				et.setSelection(et.getText().length());
			}

			et.setOnEditorActionListener(this);
		});
	}

	public void hideKeyboard() {
		if (!BuildConfig.AUTO) return;
		getActivity().onSuccess(a -> a.getAppActivity().stopInput());
	}

	private boolean isKeyboardActive() {
		if (!BuildConfig.AUTO) return false;

		FermataActivity a = getActivity().map(MainActivityDelegate::getAppActivity).peek();
		return (a != null) && a.isInputActive();
	}

	@Override
	public void afterTextChanged(Editable s) {
		if (BuildConfig.AUTO) setTextInput(s);
	}

	@Override
	public boolean onEditorAction(TextView v, int actionId, @Nullable KeyEvent event) {
		if (!BuildConfig.AUTO) return false;

		switch (actionId) {
			case EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_SEND,
					EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_DONE -> {
				submitForm();
				hideKeyboard();
			}
		}

		return false;
	}

	@Override
	public boolean onInterceptTouchEvent(MotionEvent ev) {
		lastTouch = SystemClock.uptimeMillis();
		FermataChromeClient chrome = getWebChromeClient();

		if ((chrome != null) && chrome.isFullScreen()) {
			chrome.onTouchEvent(this, ev);
		} else if (BuildConfig.AUTO) {
			FermataActivity a = getActivity().map(MainActivityDelegate::getAppActivity).peek();

			if ((a != null) && a.isInputActive()) {
				a.stopInput();
				return true;
			}
		}

		return super.onInterceptTouchEvent(ev);
	}

	private FutureSupplier<MainActivityDelegate> getActivity() {
		return MainActivityDelegate.getActivityDelegate(getContext());
	}

	static final class UserAgent {
		private static final Pattern pattern =
				Pattern.compile(".+ AppleWebKit/(\\S+) .+ Chrome/(\\S+) .+");
		static String ua;
		static String uaDesktop;

		static String getUa(WebSettings s, WebBrowserAddon a) {
			if (ua != null) return ua;

			String ua = s.getUserAgentString();
			Matcher m = pattern.matcher(ua);

			if (m.matches()) {
				String av;
				if (VERSION.SDK_INT >= VERSION_CODES.R) av = VERSION.RELEASE_OR_CODENAME;
				else av = VERSION.RELEASE;
				String wv = m.group(1);
				String cv = m.group(2);
				UserAgent.ua = a.getUserAgent().replace("{ANDROID_VERSION}", av)
						.replace("{WEBKIT_VERSION}", requireNonNull(wv))
						.replace("{CHROME_VERSION}", requireNonNull(cv));
				UserAgent.ua = normalize(UserAgent.ua);
				if (UserAgent.ua.isEmpty()) UserAgent.ua = ua;
			} else {
				Log.w("User-Agent does not match the pattern ", pattern, ": " + ua);
				UserAgent.ua = ua;
			}

			return UserAgent.ua;
		}

		static String getUaDesktop(WebSettings s, WebBrowserAddon a) {
			if (uaDesktop != null) return uaDesktop;

			String ua = s.getUserAgentString();
			Matcher m = pattern.matcher(ua);

			if (m.matches()) {
				String wv = m.group(1);
				String cv = m.group(2);
				uaDesktop = a.getUserAgentDesktop().replace("{WEBKIT_VERSION}", requireNonNull(wv))
						.replace("{CHROME_VERSION}", requireNonNull(cv));
			} else {
				Log.w("User-Agent does not match the pattern ", pattern, ": " + ua);
				int i1 = ua.indexOf('(') + 1;
				int i2 = ua.indexOf(')', i1);
				uaDesktop = ua.substring(0, i1) + "X11; Linux x86_64" +
						ua.substring(i2).replace(" Mobile ", " ").replaceFirst(" Version/\\d+\\.\\d+ ", " ");
			}

			return uaDesktop = normalize(uaDesktop);
		}

		private static String normalize(String ua) {
			try (SharedTextBuilder b = SharedTextBuilder.get()) {
				int cut = 0;
				boolean changed = false;

				for (int i = 0, n = ua.length(); i < n; i++) {
					char c = ua.charAt(i);

					if (c <= ' ') {
						if ((b.length() == 0) || (ua.charAt(i - 1) == ' ')) {
							changed = true;
							continue;
						} else if (c != ' ') {
							b.append(' ');
							changed = true;
							continue;
						}
					}

					b.append(c);
				}

				for (int i = b.length() - 1; i >= 0; i--) {
					if (b.charAt(i) == ' ') cut++;
					else break;
				}

				if (cut != 0) {
					changed = true;
					b.setLength(b.length() - cut);
				}

				return changed ? b.toString() : ua;
			}
		}
	}
}
