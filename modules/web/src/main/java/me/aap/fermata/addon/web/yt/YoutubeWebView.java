package me.aap.fermata.addon.web.yt;

import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_ERR;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_EVENT;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_FULL_SCREEN;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_ENDED;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_FOUND;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_PAUSED;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_PLAYING;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_PROGRESS;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_QUALITIES;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_LOG;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VOICE;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.SystemClock;
import android.support.v4.media.session.PlaybackStateCompat;
import android.util.AttributeSet;
import android.webkit.CookieManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.addon.web.FermataChromeClient;
import me.aap.fermata.addon.web.FermataJsInterface;
import me.aap.fermata.addon.web.FermataWebView;
import me.aap.fermata.addon.web.WebSpeech;
import me.aap.fermata.addon.web.WebVoice;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.async.Promise;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore;

/**
 * @author Andrey Pavlenko
 */
public class YoutubeWebView extends FermataWebView {
	private static final String CLEAR_HIGHEST_VIDEO_QUALITY_JS =
			"function clearFermataQ() {\n" +
					"  if (!window.__fermataQ) return;\n" +
					"  if (window.__fermataQ.timeout) clearTimeout(window.__fermataQ.timeout);\n" +
					"  if (window.__fermataQ.player && window.__fermataQ.handler) {\n" +
					"    try { window.__fermataQ.player.removeEventListener('onStateChange', window.__fermataQ.handler); } catch(e) {}\n" +
					"  }\n" +
					"  window.__fermataQ = null;\n" +
					"}\n";
	private YoutubeJsInterface js;
	// Reported by the page: the bare video, which has no YouTube controls, is what's in full screen
	boolean videoFullScreen;
	// Going back from a page without history loads the home: clear the page left from its history
	private boolean homeAsFirstPage;
	// The video this page is reopening, set as it was once it starts playing
	@Nullable
	private Video reopening;

	// left: when it stopped playing, as SystemClock.elapsedRealtime(), or now if it's playing
	record Video(String url, long position, boolean playing, long left) {
		Video(String url, long position, boolean playing) {
			this(url, position, playing, SystemClock.elapsedRealtime());
		}
	}

	public YoutubeWebView(Context context) {
		super(context);
	}

	public YoutubeWebView(Context context, AttributeSet attrs) {
		super(context, attrs);
	}

	public YoutubeWebView(Context context, AttributeSet attrs, int defStyle) {
		super(context, attrs, defStyle);
	}

	@Override
	protected FermataJsInterface createJsInterface() {
		MainActivityDelegate a = MainActivityDelegate.get(getContext());
		return js = new YoutubeJsInterface(this, new YoutubeMediaEngine(this, a));
	}

	@Override
	public YoutubeAddon getAddon() {
		return (YoutubeAddon) super.getAddon();
	}

	@Override
	public void onPreferenceChanged(PreferenceStore store, List<PreferenceStore.Pref<?>> prefs) {
		super.onPreferenceChanged(store, prefs);

		if (getAddon().autoHighestQualityChanged(prefs) || getAddon().dataSaverChanged(prefs)) {
			if (wantsQualityControl()) setHighestVideoQuality();
			else clearHighestVideoQuality();
		}

		if (YoutubeSponsorBlock.isPreferenceChanged(prefs)) injectSponsorBlock();
	}

	@Override
	public void loadUrl(@NonNull String url) {
		Log.d("Loading URL: " + url);
		super.loadUrl(url);
	}

	// A page opened directly, e.g. a resumed video, has no history to go back to: going back still
	// leads to YouTube's home, as from any page reached from it
	@Override
	public boolean canGoBack() {
		if (super.canGoBack()) return true;
		String url = getUrl();
		return (url != null) && !YoutubeUrls.isHomeUrl(url);
	}

	@Override
	public void goBack() {
		MediaSessionCallback cb = MainActivityDelegate.get(getContext()).getMediaSessionCallback();
		if (cb.getEngine() instanceof YoutubeMediaEngine) cb.onStop();

		if (super.canGoBack()) {
			super.goBack();
		} else {
			// The home becomes the first page once loaded, as if the page had been reached from it
			homeAsFirstPage = true;
			loadUrl(YoutubeUrls.HOME);
		}
	}

	@Override
	public void onActivityEvent(MainActivityDelegate a, long e) {
		// The page is gone with its activity (e.g. Fermata Auto exited from Android Auto), and nothing
		// can continue its playback. Switching to another section only detaches it until it's shown again.
		if ((e == ACTIVITY_DESTROY) && (js != null)) js.pageRemoved();
		super.onActivityEvent(a, e);
	}

	/**
	 * A car screen has no saved state to restore its page from, as a phone screen does, and a car that's
	 * switched off doesn't always close it. When a new one opens while the previous one's page is still
	 * there with a video, take it over, as "Resume last video" would, within its time limit. The previous
	 * page is stopped either way.
	 */
	@Nullable
	static Video takeOverVideo(MediaSessionCallback cb, YoutubeWebView page) {
		if (!(cb.getEngine() instanceof YoutubeMediaEngine eng) || (eng.getWebView() == page)) return null;
		Video v = eng.getWebView().getVideo(cb);
		if (v == null) return null;
		cb.onStop();
		return page.getAddon().isRecentInCar(v.left()) ? v : null;
	}

	// The video playing or paused on this page
	@Nullable
	private Video getVideo(MediaSessionCallback cb) {
		if (!(cb.getEngine() instanceof YoutubeMediaEngine eng) || (eng.getWebView() != this)) return null;
		String url = getUrl();
		if (!YoutubeUrls.isVideoUrl(url)) return null;
		PlaybackStateCompat st = cb.getPlaybackState();
		int state = st.getState();
		boolean playing = (state == PlaybackStateCompat.STATE_PLAYING);
		if (!playing && (state != PlaybackStateCompat.STATE_PAUSED)) return null;
		long now = SystemClock.elapsedRealtime();
		long pos = st.getPosition();
		if (!playing) return new Video(url, pos, false, st.getLastPositionUpdateTime());
		pos += (long) ((now - st.getLastPositionUpdateTime()) * st.getPlaybackSpeed());
		return new Video(url, pos, true, now);
	}

	/**
	 * Open a video at its position, playing or paused. It's set as it was when it starts playing rather
	 * than after a delay, as the page may take a while to load, e.g. in a car that's just been started.
	 */
	void reopen(Video v) {
		String url = v.url();
		if (YoutubeUrls.isVideoUrl(url)) {
			reopening = v;
			url = YoutubeUrls.withStartTime(url, v.position());
		}
		loadUrl(url);
	}

	// Called when this page's video starts playing
	boolean isReopeningPaused() {
		return (reopening != null) && !reopening.playing();
	}

	void videoPlaying() {
		Video v = reopening;
		if (v == null) return;
		reopening = null;
		// Pausing from the page, its pause event then updates the session as any other pause does.
		// YouTube may also start a video that the page opens by itself muted: unmute it, or it would
		// play muted, without taking the audio focus, as soon as it's resumed.
		loadUrl("javascript:var v = document.querySelector('video');\n" +
				(v.playing() ? "" : "if (v != null) v.pause();\n") +
				"var p = document.getElementById('movie_player');\n" +
				"try { if ((p != null) && p.unMute) p.unMute(); } catch (e) {}\n" +
				"if (v != null) v.muted = false;");
	}

	@Override
	protected void urlChanged(String url) {
		MediaSessionCallback.ev("page " + (YoutubeUrls.isVideoUrl(url) ? "video" : "other"));
		MainActivityDelegate.get(getContext()).getMediaSessionCallback().reassertFocus();
		if (YoutubeUrls.isVideoUrl(url)) {
			// Another video opened before the reopened one started
			if ((reopening != null) &&
					!YoutubeUrls.videoId(url).equals(YoutubeUrls.videoId(reopening.url()))) reopening = null;
			return;
		}
		// Leaving the video within the page (e.g. YouTube's own back button) leaves it like goBack(),
		// even though YouTube keeps playing it as a muted preview
		MainActivityDelegate a = MainActivityDelegate.get(getContext());
		MediaSessionCallback cb = a.getMediaSessionCallback();
		if ((cb.getEngine() instanceof YoutubeMediaEngine eng) && (eng.getWebView() == this)) {
			// Experiment: on the car screen pause instead of stopping, so that the session stays in the
			// "paused" state, in which the car's media buttons keep reaching the app
			if (a.isCarActivity()) cb.onPause();
			else cb.onStop();
		}
	}

	@Override
	protected void pageLoaded(String uri) {
		if (homeAsFirstPage && YoutubeUrls.isHomeUrl(uri)) {
			homeAsFirstPage = false;
			clearHistory();
		}
		attachListeners();
		injectSponsorBlock();
		addFocusHighlight();
		injectVoiceButton();
		WebVoice.injectDictation(this);
		CookieManager.getInstance().flush();
	}

	protected void submitForm() {
		if (!me.aap.fermata.BuildConfig.AUTO) return;
		loadUrl("javascript:\n" +
				"var e = new KeyboardEvent('keydown',\n" +
				"{ code: 'Enter', key: 'Enter', keyCode: 13, view: window, bubbles: true });\n" +
				"document.activeElement.dispatchEvent(e);\n" +
				"e = new KeyboardEvent('keyup',\n" +
				"{ code: 'Enter', key: 'Enter', keyCode: 13, view: window, bubbles: true });\n" +
				"document.activeElement.dispatchEvent(e);");
	}

	private void attachListeners() {
		String debug = BuildConfig.D ? JS_EVENT + "(" + JS_VIDEO_FOUND + ", null);\n" : "";
		String scale = getAddon().getScale().prefName();
		loadUrl("javascript:\n" +
				// Muted autoplay previews in the feeds reuse the player, they are not user playback.
				// The video pages are the same as in isVideoUrl(): keep the two in sync.
				"function isPreview(v) {\n" +
				"  return v.muted && !/^\\/(watch|shorts|live|embed)/.test(location.pathname);\n" +
				"}\n" +
				"function videoEvent(v, e) {\n" +
				"  if (isPreview(v)) {\n" +
				"    if (!v.fermataPlaying) return;\n" +
				"    e = " + JS_VIDEO_PAUSED + ";\n" +
				"  }\n" +
				"  v.fermataPlaying = (e === " + JS_VIDEO_PLAYING + ");\n" +
				"  " + JS_EVENT + "(e, (e === " + JS_VIDEO_ENDED + ") ? fermataVideoUrl() : v.currentSrc);\n" +
				"}\n" +
				"function attachVideoListeners(v) {\n" +
				"  if (v.getAttribute('FermataAttached') === 'true') return;\n" +
				"  v.setAttribute('FermataAttached', 'true');\n" +
				"  v.style.objectFit = '" + scale + "';\n" + debug +
				"  if ((v.currentTime > 0) && !v.paused && !v.ended) videoEvent(v, " + JS_VIDEO_PLAYING + ");\n" +
				"  v.addEventListener('playing', function(e) {\n" +
				"    v.fermataStopped = false;\n" +
				"    videoEvent(v, " + JS_VIDEO_PLAYING + ");\n" +
				"  });\n" +
				// Stopping resets the position: not one to resume from. A muted video on a video page is still
				// playback (only a muted one elsewhere is a feed preview), so its progress is saved too.
				"  v.addEventListener('pause', function(e) {\n" +
				"    if (!isPreview(v) && !v.fermataStopped) " + JS_EVENT + "(" + JS_VIDEO_PROGRESS +
				", Math.floor(v.currentTime) + '|' + fermataVideoUrl());\n" +
				"    videoEvent(v, " + JS_VIDEO_PAUSED + ");\n" +
				"  });\n" +
				"  v.addEventListener('timeupdate', function(e) {\n" +
				"    if (isPreview(v) || v.fermataStopped) return;\n" +
				"    var t = Math.floor(v.currentTime);\n" +
				"    if ((t % 5 != 0) || (t === v.fermataProgress)) return;\n" +
				"    v.fermataProgress = t;\n" +
				"    " + JS_EVENT + "(" + JS_VIDEO_PROGRESS + ", t + '|' + fermataVideoUrl());\n" +
				"  });\n" +
				"  v.addEventListener('ended', function(e) { videoEvent(v, " + JS_VIDEO_ENDED + "); });\n" +
				// A muted preview unmuted in place becomes the user's playback
				"  v.addEventListener('volumechange', function(e) {\n" +
				"    if (!v.paused && !v.fermataPlaying && !isPreview(v)) videoEvent(v, " + JS_VIDEO_PLAYING + ");\n" +
				"  });\n" +
				"}\n" +
				// Search results and the home feed play videos inline, so the page URL is not
				// always the video URL. The player element knows the video id.
				"function fermataVideoUrl() {\n" +
				"  var h = location.href;\n" +
				"  if ((h.indexOf('/watch?') >= 0) || (h.indexOf('/shorts/') >= 0)) return h;\n" +
				"  var p = document.getElementById('movie_player') ||" +
				" document.querySelector('.html5-video-player');\n" +
				"  try {\n" +
				"    var d = p && p.getVideoData && p.getVideoData();\n" +
				"    if (d && d.video_id) return location.origin + '/watch?v=' + d.video_id;\n" +
				"  } catch (e) {}\n" +
				"  try {\n" +
				"    var u = p && p.getVideoUrl && p.getVideoUrl();\n" +
				"    if (u) return u;\n" +
				"  } catch (e) {}\n" +
				"  return '';\n" +
				"}\n" +
				"function findVideo() {\n" +
				"  var video = document.querySelectorAll('video');" +
				"  video.forEach(attachVideoListeners);\n" +
				"   setTimeout(findVideo, 1000);\n" +
				"}\n" +
				"if (!window.__fermataFullScreen) {\n" +
				"  window.__fermataFullScreen = true;\n" +
				"  document.addEventListener('fullscreenchange', function() {\n" +
				"    var e = document.fullscreenElement;\n" +
				"    " + JS_EVENT + "(" + JS_FULL_SCREEN + ", e ? e.tagName : null);\n" +
				"  });\n" +
				"}\n" +
				"findVideo();");
	}

	private void injectSponsorBlock() {
		String script = YoutubeSponsorBlock.getScript(getContext(), getAddon().getPreferenceStore());
		if (!script.isEmpty()) evaluateJavascript(script, result -> configureSponsorBlock());
		else configureSponsorBlock();
	}

	private void configureSponsorBlock() {
		evaluateJavascript("if (window.FermataSponsorBlock) window.FermataSponsorBlock.configure(" +
				YoutubeSponsorBlock.getConfigJson(getAddon().getPreferenceStore()) + ");", null);
	}

	/**
	 * A WebView accepts a page's full screen request only as a result of a real user gesture: the request
	 * made by a script injected by a voice command (or by the auto full screen) is rejected, unless the
	 * user has recently touched the screen. So the same trick as the browser tab is used (see
	 * FermataWebView.requestFullScreen()): a transparent layer is put over the page, a real tap is sent
	 * to it, and the click on the layer starts the full screen - via YouTube's own button when available,
	 * else of the player, else of the video itself. A refused request falls back to the next one, and if
	 * none succeeds, the user is told so.
	 */
	private static final String FULLSCREEN_TAP_JS = """
			(function () {
			  var all = document.querySelectorAll('video'), v = null, best = -1;
			  for (var i = 0; i < all.length; i++) {
			    var r = all[i].getBoundingClientRect();
			    var s = (all[i].paused ? 0 : 1e9) + r.width * r.height;
			    if (s > best) { best = s; v = all[i]; }
			  }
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
			    if (!v) return;
			    var p = v.closest('#player-container-id') || v.closest('.html5-video-player');
			    var b = p && p.querySelector('button.fullscreen-icon');
			    function fs(el) {
			      if ('requestFullscreen' in el) return el.requestFullscreen();
			      if ('webkitRequestFullscreen' in el) return Promise.resolve(el.webkitRequestFullscreen());
			      return Promise.reject('Method requestFullscreen not found in ' + el);
			    }
			    function full() {
			      return document.fullscreenElement || document.webkitFullscreenElement;
			    }
			    function player() {
			      fs(p || v).catch(function (err) { __JS_EVENT__(__JS_ERR__, '' + err); });
			    }
			    function video() {
			      fs(v).catch(function (err) { __JS_EVENT__(__JS_ERR__, '' + err); });
			    }
			    if (b) {
			      b.click();
			      setTimeout(function () { if (!full()) (p ? player() : video()); }, 800);
			      setTimeout(function () { if (!full()) video(); }, 1800);
			    } else {
			      player();
			      setTimeout(function () { if (!full()) video(); }, 1000);
			    }
			  }, true);
			  (document.body || document.documentElement).appendChild(o);
			  setTimeout(function () { o.remove(); }, 3000);
			})();
			"""
			.replace("__JS_EVENT__", JS_EVENT).replace("__JS_ERR__", String.valueOf(JS_ERR));

	protected boolean requestFullScreen() {
		evaluateJavascript(FULLSCREEN_TAP_JS, null);
		postDelayed(this::tapForFullScreen, 200); // let the layer appear
		postDelayed(() -> {
			FermataChromeClient c = getWebChromeClient();
			if ((c == null) || c.isFullScreen()) return;
			c.cancelFullScreenRequest();
			WebVoice.say(this, "Couldn't enter full screen");
		}, 3000);
		return true;
	}

	void play() {
		loadUrl("javascript:var v = document.querySelector('video'); if (v != null) v.play();");
	}

	void pause() {
		loadUrl("javascript:var v = document.querySelector('video'); if (v != null) v.pause();");
	}

	void stop() {
		// Not a position to save for "Resume last video": the listeners skip the progress of this reset
		loadUrl("javascript:var v = document.querySelector('video');\n" +
				"if (v != null) { v.fermataStopped = true; v.currentTime = 0; v.pause(); }");
	}

	void prev() {
		prevNext(false);
	}

	void next() {
		prevNext(true);
	}

	private void prevNext(boolean next) {
		evaluateJavascript("""
				(function() {
				  const p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');
				  const fn = '%s';
				  if (!p || (typeof p[fn] !== 'function')) return false;
				  p[fn]();
				  return true;
				})();
				""".formatted(next ? "nextVideo" : "previousVideo"), r -> {
			if ("true".equals(r)) return;
			// Player API not available, fall back to the page's prev/next buttons
			FermataChromeClient chrome = getWebChromeClient();
			if (chrome == null) return;
			chrome.exitFullScreen().thenRun(() -> evaluateJavascript("""
					setTimeout(() => {
					  const buttons = document.querySelectorAll('button.player-middle-controls-prev-next-button');
					  if (buttons.length > %1$d) buttons[%1$d].click();
					}, 600);
					""".formatted(next ? 1 : 0), null));
		});
	}

	FutureSupplier<Long> getDuration() {
		return getMilliseconds("duration");
	}

	FutureSupplier<Long> getPosition() {
		return getMilliseconds("currentTime");
	}

	FutureSupplier<String> getVideoQualities() {
		Promise<String> p = js.getResultPromise();
		loadUrl("javascript:\n" +
				"function retryGetVideoQualities(attempt, openMenu) {\n" +
				"  if (attempt < 10) setTimeout(getVideoQualities, 100, attempt + 1, openMenu);\n" +
				"  else " + JS_EVENT + '(' + JS_VIDEO_QUALITIES + ", null);\n" +
				"  return null;\n" +
				"}\n" +
				"function getVideoQualities(attempt, openMenu) {\n" +
				"  if (openMenu) {\n" +
				"    var b = document.querySelector('.player-settings-icon');\n" +
				"    if (b == null) return retryGetVideoQualities(attempt, true);\n" +
				"    b.click();\n" +
				"  }\n" +
				"  var settings = document.querySelector('.player-quality-settings');\n" +
				"  if (settings == null) return retryGetVideoQualities(attempt, false);\n" +
				"  var select = settings.querySelector('.select');\n" +
				"  if (select == null) return retryGetVideoQualities(attempt, false);\n" +
				"  var options = select.querySelectorAll('.option');\n" +
				"  var result = '';\n" +
				"  for (let i = 0; i < options.length; i++) {\n" +
				"    if (i != 0) result += ';';\n" +
				"    if (i == select.selectedIndex) result += '*';\n" +
				"    result += options[i].innerText;\n" +
				"  }\n" +
				"  " + JS_EVENT + '(' + JS_VIDEO_QUALITIES + ", result);\n" +
				"  setTimeout(()=> {settings.parentNode.parentNode.querySelector('" +
				".c3-material-button-button').click();}, 100);\n" +
				"  return result;\n" +
				"}\n" +
				"getVideoQualities(0, true);");
		return p;
	}

	void setVideoQuality(int idx) {
		loadUrl("javascript:\n" +
				"function retrySetVideoQuality(idx, attempt, openMenu) {\n" +
				"  if (attempt < 10) setTimeout(setVideoQuality, 100, idx, attempt + 1, openMenu);\n" +
				"  return false;\n" +
				"}\n" +
				"function setVideoQuality(idx, attempt, openMenu) {\n" +
				"  if (openMenu) {\n" +
				"    var b = document.querySelector('.player-settings-icon');\n" +
				"    if (b == null) return retrySetVideoQuality(idx, attempt, true);\n" +
				"    b.click();\n" +
				"  }\n" +
				"  var settings = document.querySelector('.player-quality-settings');\n" +
				"  if (settings == null) return retrySetVideoQuality(idx, attempt, false);\n" +
				"  var select = settings.querySelector('.select');\n" +
				"  if (select == null) return retrySetVideoQuality(idx, attempt, false);\n" +
				"  var options = select.querySelectorAll('.option');\n" +
				"  var evt = document.createEvent(\"HTMLEvents\");\n" +
				"  evt.initEvent(\"change\", true, true);\n" +
				"  select.selectedIndex = idx;\n" +
				"  options[idx].selected = true;\n" +
				"  select.dispatchEvent(evt);\n" +
				"  setTimeout(()=> {settings.parentNode.parentNode.querySelector('" +
				".c3-material-button-button').click();}, 100);\n" +
				"  return true;\n" +
				"}\n" +
				"setVideoQuality(" + idx + ", 0, true);");
	}

	// On a metered network, e.g. mobile data
	private boolean onMobileData() {
		try {
			ConnectivityManager cm = (ConnectivityManager) getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
			return (cm != null) && cm.isActiveNetworkMetered();
		} catch (Exception ex) {
			Log.d(ex);
			return false;
		}
	}

	// The tallest video allowed by the data saver right now, 0 for no limit
	private int qualityCap() {
		int max = getAddon().dataSaverMax();
		return ((max > 0) && onMobileData()) ? max : 0;
	}

	boolean wantsQualityControl() {
		return getAddon().autoHighestQuality() || (qualityCap() > 0);
	}

	void setHighestVideoQuality() {
		loadUrl("javascript:\n" +
				"(function() {\n" +
				CLEAR_HIGHEST_VIDEO_QUALITY_JS +
				"  clearFermataQ();\n" +
				"  var state = window.__fermataQ = { player: null, handler: null, timeout: null, attempts: 0 };\n" +
				"  var cap = " + qualityCap() + ";\n" +
				"  var HEIGHTS = {highres: 4320, hd2880: 2880, hd2160: 2160, hd1440: 1440, hd1080: 1080," +
				" hd720: 720, large: 480, medium: 360, small: 240, tiny: 144};\n" +
				"  function getPlayer() {\n" +
				"    return document.querySelector('#movie_player') || document.querySelector('.html5-video-player');\n" +
				"  }\n" +
				"  function applyHighest(p) {\n" +
				"    if (!p || typeof p.getAvailableQualityLevels !== 'function') return false;\n" +
				"    var levels = p.getAvailableQualityLevels();\n" +
				"    if (!levels || levels.length === 0) return false;\n" +
				"    var best = null, last = null;\n" +
				"    for (var i = 0; i < levels.length; i++) {\n" +
				"      if (levels[i] === 'auto') continue;\n" +
				"      last = levels[i];\n" +
				"      var h = HEIGHTS[levels[i]] || 0;\n" +
				"      if ((cap <= 0) || (h <= cap)) { best = levels[i]; break; }\n" +
				"    }\n" +
				"    if (!best) best = last;\n" +
				"    if (!best) return false;\n" +
				"    if (p.getPlaybackQuality && p.getPlaybackQuality() === best) return true;\n" +
				"    if (typeof p.setPlaybackQualityRange === 'function') p.setPlaybackQualityRange(best, best);\n" +
				"    else if (typeof p.setPlaybackQuality === 'function') p.setPlaybackQuality(best);\n" +
				"    else return false;\n" +
				"    return true;\n" +
				"  }\n" +
				"  function install() {\n" +
				"    var p = getPlayer();\n" +
				"    if (!p || typeof p.addEventListener !== 'function') {\n" +
				"      if (++state.attempts < 50) state.timeout = setTimeout(install, 200);\n" +
				"      return;\n" +
				"    }\n" +
				"    state.player = p;\n" +
				"    state.handler = function(s) {\n" +
				"      if ((s === 1) || (s === 3)) applyHighest(getPlayer() || p);\n" +
				"    };\n" +
				"    p.addEventListener('onStateChange', state.handler);\n" +
				"    applyHighest(p);\n" +
				"  }\n" +
				"  install();\n" +
				"})();");
	}

	void clearHighestVideoQuality() {
		loadUrl("javascript:\n" +
				"(function() {\n" +
				CLEAR_HIGHEST_VIDEO_QUALITY_JS +
				"  clearFermataQ();\n" +
				"})();");
	}

	private FutureSupplier<Long> getMilliseconds(String value) {
		Promise<Long> p = new Promise<>();
		evaluateJavascript(
				"(function(){var v = document.querySelector('video'); return (v != null) ? v." + value +
						" : 0})();",
				v -> {
					try {
						p.complete((long) (Double.parseDouble(v) * 1000));
					} catch (NumberFormatException ex) {
						Log.d(ex);
						p.complete(0L);
					}
				});
		return p;
	}

	void setPosition(long position) {
		double pos = position / 1000d;
		// Seek through YouTube's player API when available: setting currentTime on the media
		// element directly may be ignored or reverted by the player.
		evaluateJavascript("""
				(function() {
				  const s = %s;
				  const p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');
				  if (p && (typeof p.seekTo === 'function')) { p.seekTo(s, true); return; }
				  const v = document.querySelector('video');
				  if (v != null) v.currentTime = s;
				})();
				""".formatted(Double.toString(pos)), null);
	}

	FutureSupplier<Float> getSpeed() {
		Promise<Float> p = new Promise<>();
		evaluateJavascript(
				"(function(){var v = document.querySelector('video'); return (v != null) ? v" +
						".playbackRate" +
						" " +
						": 0})();",
				v -> {
					try {
						p.complete(Float.parseFloat(v));
					} catch (NumberFormatException ex) {
						Log.d(ex);
						p.complete(1f);
					}
				});
		return p;
	}

	void setSpeed(float speed) {
		loadUrl("javascript:var v = document.querySelector('video'); if (v != null) v.playbackRate =" +
				" " +
				speed + ";");
	}

	FutureSupplier<String> getVideoTitle() {
		Promise<String> p = new Promise<>();
		// The page title is updated only some time after a video is opened, the player knows it already
		evaluateJavascript("""
				(function() {
				  var v = document.querySelector('video');
				  var p = v && v.closest('#movie_player');
				  var d = p && p.getVideoData && p.getVideoData();
				  return (d && d.title) || document.title;
				})()""", json -> {
			// evaluateJavascript() returns its result as JSON, so a string comes quoted and escaped
			try {
				Object v = new JSONTokener(json).nextValue();
				p.complete((v instanceof String) ? (String) v : null);
			} catch (JSONException ex) {
				p.complete(json);
			}
		});
		return p;
	}

	// Voice selection: a mic button on the page starts the speech recognizer. What is said ("select",
	// "choose" or "play" followed by a full or partial video title) clicks the best matching video.
	private static final String VOICE_BUTTON_JS = """
			(function() {
			  var old = window.__fermataVoice;
			  if (old && old.btn && document.body && document.body.contains(old.btn)) return;
			  if (!document.body) return;
			
			  var btn = document.createElement('button');
			  btn.textContent = '\\uD83C\\uDFA4';
			  btn.setAttribute('aria-label', 'Voice select');
			  btn.style.cssText = 'position:fixed;right:16px;bottom:110px;width:64px;height:64px;' +
			    'border-radius:32px;border:0;background:#cc0000;color:#fff;font-size:28px;' +
			    'z-index:2147483647;opacity:0.9;padding:0;';
			  var lp = null;
			  var longDone = false;
			  var cancelLp = function() {
			    if (lp) {
			      clearTimeout(lp);
			      lp = null;
			    }
			  };
			  btn.addEventListener('pointerdown', function() {
			    longDone = false;
			    lp = setTimeout(function() {
			      lp = null;
			      longDone = true;
			      __LOG_CALL__;
			    }, 800);
			  }, true);
			  btn.addEventListener('pointerup', cancelLp, true);
			  btn.addEventListener('pointercancel', cancelLp, true);
			  btn.addEventListener('click', function(e) {
			    e.preventDefault();
			    e.stopPropagation();
			    if (longDone) {
			      longDone = false;
			      return;
			    }
			    __EVENT_CALL__;
			  }, true);
			
			  var m = document.createElement('div');
			  m.style.cssText = 'position:fixed;left:50%;bottom:190px;transform:translateX(-50%);' +
			    'max-width:80%;background:rgba(0,0,0,0.85);color:#fff;padding:10px 16px;' +
			    'border-radius:8px;font-size:18px;z-index:2147483647;display:none;text-align:center;';
			
			  window.__fermataVoice = {
			    btn: btn,
			    msg: function(t, ms) {
			      m.textContent = t;
			      m.style.display = 'block';
			      clearTimeout(m._t);
			      m._t = setTimeout(function() { m.style.display = 'none'; }, ms || 4000);
			    },
			    busy: function(b) {
			      btn.style.background = b ? '#1a73e8' : '#cc0000';
			    }
			  };
			  document.body.appendChild(btn);
			  document.body.appendChild(m);
			})();
			""";

	private static final String VOICE_PLAY_JS = """
			(function(spoken) {
			  function norm(s) {
			    return String(s || '').toLowerCase().normalize('NFC')
			      .replace(/[^\\p{L}\\p{M}\\p{N}\\s]/gu, ' ').replace(/\\s+/g, ' ').trim();
			  }
			  function words(s) {
			    var n = norm(s);
			    return n ? n.split(' ') : [];
			  }
			  function strip(s) {
			    return norm(s).replace(/^(?:(?:ok|okay|hey|please)\\s+)*(?:select|choose|play)(?:\\s+|$)/, '');
			  }
			  function score(q, t) {
			    var hit = 0;
			    for (var i = 0; i < q.length; i++) {
			      for (var j = 0; j < t.length; j++) {
			        if (t[j] === q[i] || (q[i].length >= 3 && t[j].indexOf(q[i]) === 0)) {
			          hit++;
			          break;
			        }
			      }
			    }
			    return hit / q.length;
			  }
			  function show(text) {
			    if (window.__fermataVoice) window.__fermataVoice.msg(text);
			  }
			
			  var q = words(strip(spoken));
			  if (!q.length) {
			    show('Say a video title');
			    return JSON.stringify({ok: false, reason: 'empty'});
			  }
			
			  var found = Object.create(null);
			  var items = [];
			  var links = document.querySelectorAll('a[href*="/watch?"], a[href*="/shorts/"]');
			  for (var i = 0; i < links.length; i++) {
			    var a = links[i];
			    if (!a.getClientRects().length) continue;
			    var key = null;
			    try {
			      var u = new URL(a.href, location.href);
			      key = (u.pathname.indexOf('/shorts/') === 0) ? u.pathname : u.searchParams.get('v');
			    } catch (e) {
			      continue;
			    }
			    if (!key) continue;
			    var text = [a.getAttribute('aria-label'), a.getAttribute('title'), a.textContent].join(' ');
			    var it = found[key];
			    if (!it) {
			      it = found[key] = {anchor: a, text: '', label: ''};
			      items.push(it);
			    }
			    it.text += ' ' + text;
			    if (!it.label) it.label = (a.getAttribute('aria-label') || a.getAttribute('title') || a.textContent || '').trim();
			  }
			
			  var best = null;
			  var bestScore = 0;
			  for (var k = 0; k < items.length; k++) {
			    var s = score(q, words(items[k].text));
			    if (s > bestScore) {
			      best = items[k];
			      bestScore = s;
			    }
			  }
			  if (!best || bestScore < 0.6) {
			    show('No match for "' + q.join(' ') + '"');
			    return JSON.stringify({ok: false, reason: 'nomatch', query: q.join(' ')});
			  }
			
			  var title = best.label.replace(/\\s+/g, ' ').substring(0, 70);
			  show('Playing: ' + title);
			  best.anchor.click();
			  return JSON.stringify({ok: true, title: title, score: bestScore});
			})(__SPOKEN__);
			""";

	private void injectVoiceButton() {
		evaluateJavascript(VOICE_BUTTON_JS.replace("__EVENT_CALL__", JS_EVENT + "(" + JS_VOICE + ", null)")
				.replace("__LOG_CALL__", JS_EVENT + "(" + JS_LOG + ", null)"), null);
	}

	private boolean logShown;

	/** Whether the log of the session events is shown on the page. */
	boolean isLogShown() {
		return logShown;
	}

	/** A long press of the mic button shows or hides the log of the session events. */
	void toggleLog() {
		logShown = !logShown;
		if (logShown) {
			MediaSessionCallback.eventSink = this::showLog;
			showLog(MediaSessionCallback.eventLogText());
		} else {
			MediaSessionCallback.eventSink = null;
			post(() -> evaluateJavascript("(function() {var d = document.getElementById('__fermataLog');" +
					" if (d) d.remove();})();", null));
		}
	}

	/** Listens for the commands of the YouTube screen, one after another, until "stop listening". */
	void listenAndPlay() {
		post(() -> {
			WebSpeech.stop(); // or the microphone would hear it
			MainActivityDelegate.get(getContext()).getMediaSessionCallback().reassertFocus();
			// The app shows the listening with its pill; the voice control goes on until
			// "stop listening" is said, the screen is left or the recognition keeps failing.
			// The commands go to the tab shown at the moment: the voice control started here
			// works on the other tabs as well (e.g. after switching from YouTube to the browser)
			MainActivityDelegate.get(getContext()).startSpeechRecognizer(null, false, q -> {
				if ((q == null) || q.isEmpty() || q.get(0).isBlank()) return;
				Log.d("Voice command: ", q.get(0));
				handleVoiceCommand(q.get(0));
			}, true);
		});
	}

	// "search <words>", "search for <words>": opens YouTube's search results
	private static final Pattern SEARCH_CMD = Pattern.compile(
			"^\\s*(?:(?:ok|okay|hey|please)[\\s,]+)*search\\b(?:\\s+for)?[\\s,:]*(.*)$",
			Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

	private void handleVoiceCommand(String spoken) {
		runVoiceText(spoken);
	}

	/**
	 * Runs what was said: one command or several in a row ("search for cats and then play the first
	 * one"). Also gets what is said after "YouTube tab".
	 */
	void runVoiceText(String spoken) {
		WebVoice.runText(this, spoken, true, this::isYoutubeCommand, this::runOneVoiceCommand);
	}

	boolean isPageCommand(String text) {
		return WebVoice.isCommand(this, text, true, this::isYoutubeCommand);
	}

	/** The commands of the YouTube screen itself (the others are in WebVoice). */
	private boolean isYoutubeCommand(String t) {
		return SEARCH_CMD.matcher(t).matches() || NEXT_CMD.matcher(t).matches() ||
				PREV_CMD.matcher(t).matches() || HOME_CMD.matcher(t).matches() ||
				SB_SKIP_CMD.matcher(t).matches() || SB_UNDO_CMD.matcher(t).matches() ||
				SB_HIGHLIGHT_CMD.matcher(t).matches() || SB_TOGGLE_CMD.matcher(t).matches();
	}

	private boolean runOneVoiceCommand(String spoken) {
		Matcher m = SEARCH_CMD.matcher(spoken);
		if (m.matches()) {
			String query = m.group(1).replaceAll("[.!?,]+$", "").trim();
			if (query.isEmpty()) voiceMessage("Say what to search for");
			else searchFor(query);
			return true;
		}
		if (youtubeCommand(spoken) || WebVoice.run(this, spoken, true)) return true;
		// What is not a command is the title of a video on the page to play. But when the video
		// plays out loud, the microphone hears it: what is said isn't taken for a title then.
		MediaSessionCallback cb = MainActivityDelegate.get(getContext()).getMediaSessionCallback();
		if (cb.isPlaying() || cb.isWebAudioActive()) {
			voiceMessage("Pause the video, then say the title, or say \"search\" and what to find");
			return true;
		}
		playByTitle(spoken);
		return true;
	}

	private static final Pattern NEXT_CMD = Pattern.compile("^next(?: video| one| song| track)?$");
	private static final Pattern PREV_CMD = Pattern.compile("^(?:previous|last)(?: video| one| song| track)?$");
	private static final Pattern HOME_CMD = Pattern.compile("^(?:go )?(?:youtube )?home(?: page)?$");
	private static final Pattern SB_SKIP_CMD = Pattern.compile(
			"^skip(?: the| this| that)?(?: sponsor| sponsors| sponsored part| segment| intro| outro| promo| part)$");
	private static final Pattern SB_UNDO_CMD =
			Pattern.compile("^(?:undo|cancel|reverse)(?: the| that| last)?(?: sponsor)? skip$");
	private static final Pattern SB_HIGHLIGHT_CMD = Pattern.compile(
			"^(?:go to|jump to|skip to|take me to|show me)(?: the)? (?:highlight|best part|good part|main part|point)$");
	private static final Pattern SB_TOGGLE_CMD =
			Pattern.compile("^(?:turn|switch) (on|off) sponsor ?block$|^(enable|disable) sponsor ?block$");

	// Commands that only make sense on YouTube; the others are in WebVoice
	private boolean youtubeCommand(String spoken) {
		String t = WebVoice.clean(spoken);
		MediaSessionCallback cb = MainActivityDelegate.get(getContext()).getMediaSessionCallback();

		if (NEXT_CMD.matcher(t).matches()) {
			evaluateJavascript("(function() {var b = document.querySelector('.ytp-next-button," +
					"button[aria-label^=\"Next\"],.player-control-next-button');" +
					" if (b) { b.click(); return 'ok'; } return 'none';})()", r -> {
				if ((r != null) && r.contains("none")) cb.onSkipToNext();
			});
			return true;
		}
		if (PREV_CMD.matcher(t).matches()) {
			evaluateJavascript("(function() {var b = document.querySelector('.ytp-prev-button," +
					"button[aria-label^=\"Previous\"],.player-control-prev-button');" +
					" if (b) { b.click(); return 'ok'; } return 'none';})()", r -> {
				if ((r != null) && r.contains("none")) cb.onSkipToPrevious();
			});
			return true;
		}
		if (HOME_CMD.matcher(t).matches()) {
			loadUrl("https://m.youtube.com/");
			return true;
		}
		if (SB_SKIP_CMD.matcher(t).matches()) {
			sponsorBlockAction("skipNow()", "Skipped", "There's nothing to skip right now");
			return true;
		}
		if (SB_UNDO_CMD.matcher(t).matches()) {
			sponsorBlockAction("undoSkip()", "Went back", "There's no skip to undo");
			return true;
		}
		if (SB_HIGHLIGHT_CMD.matcher(t).matches()) {
			sponsorBlockAction("goHighlight()", "Highlight", "This video has no highlight");
			return true;
		}

		Matcher m = SB_TOGGLE_CMD.matcher(t);
		if (m.matches()) {
			boolean on = "on".equals(m.group(1)) || "enable".equals(m.group(2));
			YoutubeSponsorBlock.setEnabled(getAddon().getPreferenceStore(), on);
			voiceMessage(on ? "SponsorBlock is on" : "SponsorBlock is off");
			return true;
		}
		return false;
	}

	/** Runs one of the SponsorBlock script's voice commands and tells what happened. */
	private void sponsorBlockAction(String call, String done, String nothing) {
		evaluateJavascript("(window.FermataSponsorBlock && window.FermataSponsorBlock." + call + ") || 'off'", r -> {
			if (r == null) return;
			if (r.contains("off")) voiceMessage("SponsorBlock is off. Say turn on SponsorBlock.");
			else if (r.contains("none")) voiceMessage(nothing);
			else voiceMessage(done);
		});
	}

	void searchFor(String query) {
		Log.d("Voice search: ", query);
		loadUrl("https://m.youtube.com/results?search_query=" + Uri.encode(query));
	}

	void playByTitle(String spoken) {
		evaluateJavascript(VOICE_PLAY_JS.replace("__SPOKEN__", JSONObject.quote(spoken)), r -> {
			Log.d("Voice select: ", r);
			if ((r != null) && r.contains("\\\"ok\\\":false")) WebVoice.speak(this, "I couldn't find a matching video");
		});
	}

	void showLog(String text) {
		post(() -> evaluateJavascript("(function(t) {\n" +
				"if (!document.body) return;\n" +
				"var d = document.getElementById('__fermataLog');\n" +
				"if (!d) {\n" +
				"  d = document.createElement('pre');\n" +
				"  d.id = '__fermataLog';\n" +
				"  d.style.cssText = 'position:fixed;left:4px;top:4px;max-width:70%;margin:0;padding:4px 8px;' +\n" +
				"    'background:rgba(0,0,0,0.75);color:#0f0;font:12px monospace;z-index:2147483647;' +\n" +
				"    'pointer-events:none;white-space:pre-wrap;';\n" +
				"  document.body.appendChild(d);\n" +
				"}\n" +
				"d.textContent = t;\n" +
				"})(" + JSONObject.quote(text) + ");", null));
	}

	private void voiceMessage(String text) {
		voiceScript("if (window.__fermataVoice) window.__fermataVoice.msg(" + JSONObject.quote(text) + ");");
		WebVoice.speak(this, text);
	}

	private void voiceScript(String script) {
		evaluateJavascript(script, null);
	}

	void setScale(YoutubeAddon.VideoScale scale) {
		getAddon().setScale(scale);
		String p = scale.prefName();
		loadUrl("javascript:" +
				"document.querySelectorAll('video')" +
				".forEach(v=> v.style.objectFit = '" + p + "');");
	}
}
