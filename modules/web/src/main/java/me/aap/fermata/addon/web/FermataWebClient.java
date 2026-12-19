package me.aap.fermata.addon.web;

import static me.aap.utils.ui.activity.ActivityListener.FRAGMENT_CONTENT_CHANGED;

import android.graphics.Bitmap;
import android.net.Uri;
import android.os.SystemClock;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.webkit.WebResourceErrorCompat;
import androidx.webkit.WebViewClientCompat;
import androidx.webkit.WebViewFeature;

import java.io.ByteArrayInputStream;
import java.util.Collections;

import me.aap.fermata.addon.web.yt.YoutubeFragment;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.async.Promise;
import me.aap.utils.function.BooleanConsumer;
import me.aap.utils.log.Log;

/**
 * @author Andrey Pavlenko
 */
public class FermataWebClient extends WebViewClientCompat {
	BooleanConsumer loading;
	/** Set by the web browser fragment; YouTube has its own handling and keeps this false. */
	boolean adBlockSupported;
	/** Host of the page being displayed. Read from background threads, so volatile. */
	private volatile String pageHost;
	private long lastToast;

	@Override
	public void onPageStarted(WebView view, String url, Bitmap favicon) {
		updatePageHost(url);
		if (isAdBlockOn(view)) ((FermataWebView) view).injectAdBlockScriptIfNeeded();
		((FermataWebView) view).webAudioPageStarted();
		((FermataWebView) view).injectWebAudioScriptIfNeeded();
		if (loading != null) {
			loading.accept(true);
		} else {
			MainActivityDelegate.getActivityDelegate(view.getContext())
					.onSuccess(a -> a.setContentLoading(new Promise<>()));
		}
		super.onPageStarted(view, url, favicon);
	}

	@Override
	public void onPageFinished(WebView view, String url) {
		FermataWebView v = (FermataWebView) view;
		FutureSupplier<MainActivityDelegate> f =
				MainActivityDelegate.getActivityDelegate(v.getContext());
		f.onSuccess(a -> a.setContentLoading(Completed.completedVoid()));

		if (loading != null) {
			loading.accept(false);
			loading = null;
		}

		super.onPageFinished(view, url);
		((FermataWebView) view).hideKeyboard();
		v.pageLoaded(url);
		f.onSuccess(a -> a.fireBroadcastEvent(FRAGMENT_CONTENT_CHANGED));
	}

	@Override
	public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
		super.doUpdateVisitedHistory(view, url, isReload);
		updatePageHost(url);
		((FermataWebView) view).urlChanged(url);
	}

	private void notifyBlocked(WebView view) {
		long now = SystemClock.uptimeMillis();
		if (now - lastToast < 2500) return;
		lastToast = now;
		Toast.makeText(view.getContext(), "Pop-up blocked", Toast.LENGTH_SHORT).show();
	}

	private void updatePageHost(String url) {
		if (url == null) return;
		String h = Uri.parse(url).getHost();
		if (h != null) pageHost = h.toLowerCase(java.util.Locale.ROOT);
	}

	private boolean isAdBlockOn(WebView view) {
		return adBlockSupported && (view instanceof FermataWebView v) && v.isAdBlockOn();
	}

	@Override
	public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
		// Called on a background thread: don't touch the WebView here.
		if (adBlockSupported && (view instanceof FermataWebView v) && v.isAdBlockOn() &&
				!request.isForMainFrame() && AdBlocker.isAdRequest(request.getUrl(), pageHost)) {
			Log.d("Ad blocked: ", request.getUrl());
			return new WebResourceResponse("text/plain", "UTF-8", 204, "No Content",
					Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
		}
		return super.shouldInterceptRequest(view, request);
	}

	@Override
	public boolean shouldOverrideUrlLoading(@NonNull WebView view,
																					@NonNull WebResourceRequest request) {
		if (isAdBlockOn(view) && request.isForMainFrame() &&
				AdBlocker.blockNavigation(request.getUrl(), pageHost,
						((FermataWebView) view).hasRecentTrustedTap(), request.isRedirect())) {
			Log.d("Ad navigation blocked: ", request.getUrl());
			notifyBlocked(view);
			return true; // cancel: stay on the current page
		}

		if (isYoutubeUri(request.getUrl())) {
			try {
				MainActivityDelegate a =
						MainActivityDelegate.getActivityDelegate(view.getContext()).peek();
				if (a == null) return false;
				if (!(a.showFragment(me.aap.fermata.R.id.youtube_fragment) instanceof YoutubeFragment f))
					return false;
				f.loadUrl(request.getUrl().toString());
				return true;
			} catch (IllegalArgumentException ex) {
				Log.d(ex);
			}
		}

		return false;
	}

	public static boolean isYoutubeUri(Uri uri) {
		String host = uri.getHost();
		return ((host != null) && ((host.endsWith("youtube.com") && !host.endsWith("tv.youtube.com")) ||
				host.equals("youtu.be")));
	}

	@Override
	public void onReceivedError(@NonNull WebView view, @NonNull WebResourceRequest request,
															@NonNull WebResourceErrorCompat error) {
		if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_RESOURCE_ERROR_GET_DESCRIPTION)) {
			Log.e("Web error received: " + error.getDescription());
		} else {
			Log.e("Web error received");
		}

		super.onReceivedError(view, request, error);
	}
}
