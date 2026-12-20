package me.aap.fermata.addon.web;

import android.net.Uri;

import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Ad / pop-up blocker for the web browser (not used for YouTube).
 * <p>
 * It works on four levels:
 * <ol>
 *   <li>Network: requests to known ad / pop-under networks are dropped.</li>
 *   <li>Navigation: non-web schemes (intent:, market:...) and script-driven jumps to another
 *   site (no user gesture) are cancelled - this is what kicks you out of the video.</li>
 *   <li>Scripts: {@code window.open} is neutralised and invisible full-page click-hijack
 *   overlays are removed, so the first tap on "play" really plays the video.</li>
 *   <li>Cosmetic: common empty ad containers are hidden.</li>
 * </ol>
 * To block more, just add domains to {@link #BLOCKED_HOSTS}.
 */
public final class AdBlocker {

	/** Domains (and all their sub-domains) that are blocked. */
	private static final Set<String> BLOCKED_HOSTS = new HashSet<>(Arrays.asList(
			// Google / DoubleClick
			"doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
			"2mdn.net", "googletagservices.com", "pagead2.googlesyndication.com",
			// Big ad exchanges / SSPs / DSPs
			"adnxs.com", "adsrvr.org", "amazon-adsystem.com", "pubmatic.com", "rubiconproject.com",
			"openx.net", "casalemedia.com", "indexww.com", "smartadserver.com", "adform.net",
			"criteo.com", "criteo.net", "yieldmo.com", "teads.tv", "33across.com", "sharethrough.com",
			"triplelift.com", "lijit.com", "sovrn.com", "bidswitch.net", "contextweb.com",
			"advertising.com", "adtech.com", "adtechus.com", "serving-sys.com", "moatads.com",
			"adsafeprotected.com", "turn.com", "mathtag.com", "rlcdn.com", "adroll.com",
			// Native / content-recommendation ads
			"taboola.com", "outbrain.com", "mgid.com", "revcontent.com", "adskeeper.com",
			"lentainform.com", "zemanta.com",
			// Pop-up / pop-under / push networks (the usual culprits on video sites)
			"popads.net", "popcash.net", "propellerads.com", "onclickads.net", "onclasrv.com",
			"adsterra.com", "exoclick.com", "exosrv.com", "exdynsrv.com", "juicyads.com",
			"trafficjunky.com", "trafficfactory.com", "clickadu.com", "hilltopads.net",
			"adcash.com", "admaven.com", "ad-maven.com", "bidvertiser.com", "plugrush.com",
			"realsrv.com", "tsyndicate.com", "magsrv.com", "ero-advertising.com", "a-ads.com",
			"popunderjs.com", "pushame.com", "notix.io", "clickaine.com", "adsco.re",
			"syndication.exoclick.com", "mondiad.com", "richpush.co", "monetag.com",
			"galaksion.com", "clickadilla.com", "evadav.com", "pushground.com", "go.oclasrv.com", "yllix.com", "ad4game.com", "zedo.com",
			"admixer.net", "tapad.com", "bttrack.com", "trafficstars.com", "tsyndicate.com",
			// More ad networks, pop-up / redirect networks and ad-supporting trackers
			"adsymptotic.com", "adhigh.net", "bidr.io", "connectad.io", "gumgum.com", "undertone.com",
			"nativeads.com", "adspyglass.com", "ad.gt", "jads.co", "trafficforce.com", "traffichaus.com",
			"adsession.com", "pushnami.com", "ads-twitter.com", "ads.linkedin.com", "ads.yahoo.com",
			"adtival.network", "adxpansion.com", "adk2.co", "ad-delivery.net", "adnium.com", "adspeed.net",
			"bannerflow.com", "betweendigital.com", "clickio.com", "dable.io", "inmobi.com", "kargo.com",
			"media.net", "mediavine.com", "minutemedia.com", "onetag-sys.com", "primis.tech",
			"revive-adserver.net", "seedtag.com", "snigelweb.com", "streamrail.com", "tremorhub.com",
			"unrulymedia.com", "vidazoo.com", "adinplay.com", "adsupply.com", "aralego.com", "dtscout.com",
			"hdbcdn.com", "lnkr.us", "mcuhs.com", "tubecorporate.com", "wpadmngr.com", "xml-v4.com",
			// Adsterra / PropellerAds / ExoClick families: the pop-up and redirect domains that most
			// streaming sites use (their names change often, so these are only the common ones)
			"profitablegatecpm.com", "highperformanceformat.com", "effectivegatecpm.com",
			"profitablecpmrate.com", "effectiveratecpm.com", "highperformancedisplayformat.com",
			"profitableratecpm.com", "propellerclick.com", "propellerpops.com", "pemsrv.com",
			"popadscdn.net", "richads.com", "revenuehits.com", "adnow.com", "cpmstar.com",
			// More display / native / recommendation networks
			"adblade.com", "adbrite.com", "buysellads.com", "carbonads.com", "carbonads.net",
			"adzerk.net", "yieldlab.net", "improvedigital.com", "appnexus.com", "adition.com",
			"emxdgt.com", "sonobi.com", "gammaplatform.com", "ligatus.com", "plista.com",
			"bidtheatre.com", "adnami.io", "adkernel.com", "rtbhouse.com", "adscale.de",
			// Mobile ad SDK networks
			"adcolony.com", "applovin.com", "vungle.com", "chartboost.com", "tapjoy.com",
			"smaato.net", "mopub.com", "supersonicads.com", "ironsrc.com", "startappservice.com"
	));

	/** Third-party URLs matching this are blocked even if the host isn't listed. */
	private static final Pattern AD_URL = Pattern.compile(
			"(?i)(/pagead/|/adserver[/.?_-]|/ad[sx]?/(banner|serve|click|view)|[/._-](popunder|popads|"
					+ "clickunder|adsbygoogle)[/._?-]|[?&](popunder|clickunder)=|/prebid[./-]|/vast[/._?-]"
					+ "(tag|ad)|/ads\\.js|/adframe\\.|/ad-?block-?detect)");

	/**
	 * Third-party hosts that are named like an ad server (ads.example.com, adserver3.example.net...).
	 * It needs a registrable domain after the label, so a site that is itself called "ad.nl" isn't hit.
	 */
	private static final Pattern AD_HOST = Pattern.compile(
			"^(ads?[0-9]*|adserver[0-9]*|adservice[0-9]*|adsrv[0-9]*|adsvr[0-9]*|popunder|popads?)"
					+ "[.][a-z0-9-]+[.][a-z0-9.-]+$");

	/** Schemes that may be opened from the page. Anything else (intent:, market:...) is blocked. */
	private static final Set<String> WEB_SCHEMES = new HashSet<>(Arrays.asList(
			"http", "https", "about", "data", "blob", "file", "javascript"));

	/** Schemes the user may open with a deliberate tap. */
	private static final Set<String> USER_SCHEMES = new HashSet<>(Arrays.asList(
			"mailto", "tel", "sms"));

	private static final Set<String> SECOND_LEVEL = new HashSet<>(Arrays.asList(
			"co", "com", "org", "net", "gov", "edu", "ac", "or", "ne"));

	private AdBlocker() {
	}

	/** Is this a request to an ad host (or a known ad URL pattern on a third party)? */
	public static boolean isAdRequest(Uri uri, @Nullable String pageHost) {
		String host = uri.getHost();
		if (host == null) return false;
		host = host.toLowerCase(Locale.ROOT);
		if (isBlockedHost(host)) return true;

		boolean thirdParty = (pageHost != null) && !registrableDomain(host).equals(registrableDomain(pageHost));
		return thirdParty && (AD_HOST.matcher(host).matches() || AD_URL.matcher(uri.toString()).find());
	}

	public static boolean isBlockedHost(String host) {
		for (String h = host; ; ) {
			if (BLOCKED_HOSTS.contains(h)) return true;
			int i = h.indexOf('.');
			if ((i < 0) || (h.indexOf('.', i + 1) < 0)) return false; // never test a bare TLD
			h = h.substring(i + 1);
		}
	}

	/**
	 * Decide whether a top-level navigation must be cancelled.
	 *
	 * @param pageHost   host of the page that currently is displayed
	 * @param trustedTap whether the user has just tapped a real link / submitted a form (reported by
	 *                   the injected script from a trusted, non-scripted click)
	 * @param redirect   whether this is a server redirect
	 */
	public static boolean blockNavigation(Uri target, @Nullable String pageHost, boolean trustedTap,
																				boolean redirect) {
		String scheme = target.getScheme();
		if (scheme == null) return false;
		scheme = scheme.toLowerCase(Locale.ROOT);

		if (!WEB_SCHEMES.contains(scheme)) {
			// intent:// and market:// are how ads throw you out into another app / the Play Store
			return !(trustedTap && USER_SCHEMES.contains(scheme));
		}

		String host = target.getHost();
		if (host == null) return false;
		host = host.toLowerCase(Locale.ROOT);
		if (isBlockedHost(host)) return true;

		// Sending the tab to a different site is only OK if the user tapped a real link.
		// A click handler doing location.href = "ad", a fake overlay, a script timer... are all
		// "gestures" for Android, but none of them is a real link tap.
		if (!redirect && !trustedTap && (pageHost != null) && !pageHost.isEmpty()) {
			return !registrableDomain(host).equals(registrableDomain(pageHost));
		}

		return false;
	}

	/** example.co.uk -> example.co.uk, a.b.example.com -> example.com */
	static String registrableDomain(String host) {
		String[] p = host.split("\\.");
		int n = p.length;
		if (n <= 2) return host;
		boolean ccSecondLevel = (p[n - 1].length() == 2) && SECOND_LEVEL.contains(p[n - 2]);
		int keep = ccSecondLevel ? 3 : 2;
		if (n <= keep) return host;
		StringBuilder b = new StringBuilder();
		for (int i = n - keep; i < n; i++) {
			if (b.length() != 0) b.append('.');
			b.append(p[i]);
		}
		return b.toString();
	}

	/** Script that runs at document start in every frame. Safe to run twice. */
	public static final String SCRIPT = """
			(function () {
			  if (window.__fermataAdBlock) return;
			  window.__fermataAdBlock = true;

			  // 1. Pop-ups: with a single WebView window.open() would replace the page you are watching.
			  var stub = function () {
			    return {
			      closed: true, close: function () {}, focus: function () {}, blur: function () {},
			      postMessage: function () {}, location: {href: '', replace: function () {}},
			      document: {write: function () {}, writeln: function () {}, close: function () {}}
			    };
			  };
			  try {
			    Object.defineProperty(window, 'open', {value: stub, writable: false, configurable: false});
			  } catch (e) { window.open = stub; }

			  // 1b. Pop-under trick: right after your tap on "play" a script makes a link to another site and
			  // clicks it by itself. A page has no reason to click a link to another site for you.
			  function isForeignLink(a) {
			    try {
			      if (!a || !a.hostname || a.hostname === location.hostname) return false;
			      if (a.hasAttribute('download')) return false;
			      return a.protocol === 'http:' || a.protocol === 'https:';
			    } catch (e) { return false; }
			  }
			  try {
			    var origClick = HTMLAnchorElement.prototype.click;
			    HTMLAnchorElement.prototype.click = function () {
			      if (isForeignLink(this)) return;
			      return origClick.apply(this, arguments);
			    };
			    var origDispatch = EventTarget.prototype.dispatchEvent;
			    EventTarget.prototype.dispatchEvent = function (ev) {
			      if (ev && ev.type === 'click' && !ev.isTrusted && (this instanceof HTMLAnchorElement) &&
			        isForeignLink(this)) return false;
			      return origDispatch.apply(this, arguments);
			    };
			  } catch (e) {}

			  // 2. Click-hijacking: invisible full-page link/iframe on top of the player.
			  function alphaOf(c) {
			    if (c === 'transparent') return 0;
			    var i = c.indexOf('rgba(');
			    if (i < 0) return 1;
			    var p = c.substring(i + 5).split(',');
			    return p.length >= 4 ? parseFloat(p[3]) : 1;
			  }

			  function isHijack(el) {
			    if (!el || el === document.body || el === document.documentElement) return false;
			    var tag = el.tagName;
			    if (tag !== 'A' && tag !== 'IFRAME' && tag !== 'DIV' && tag !== 'SPAN') return false;
			    var cs = getComputedStyle(el);
			    if (cs.position !== 'fixed' && cs.position !== 'absolute') return false;
			    var r = el.getBoundingClientRect();
			    var big = r.width >= innerWidth * 0.6 && r.height >= innerHeight * 0.5;
			    var invisible = parseFloat(cs.opacity) < 0.1 || cs.visibility === 'hidden' ||
			      (alphaOf(cs.backgroundColor) < 0.1 &&
			        !el.textContent.trim() && !el.querySelector('img,video,svg,canvas'));
			    if (!big || !invisible) return false;
			    if (tag === 'A') {
			      return !!el.href && el.hostname !== location.hostname;
			    }
			    if (tag === 'IFRAME') return !!el.src && new URL(el.src, location.href).hostname !== location.hostname;
			    var a = el.querySelector('a[href],iframe[src]');
			    return !!a && (a.hostname || new URL(a.src, location.href).hostname) !== location.hostname;
			  }

			  document.addEventListener('click', function (ev) {
			    var el = ev.target, depth = 0;
			    while (el && depth++ < 4) {
			      if (isHijack(el)) {
			        ev.preventDefault();
			        ev.stopImmediatePropagation();
			        var x = ev.clientX, y = ev.clientY;
			        el.style.setProperty('display', 'none', 'important');
			        var under = document.elementFromPoint(x, y);
			        el.remove();
			        if (under && under.click) under.click(); // pass the tap on: play really plays
			        return;
			      }
			      el = el.parentElement;
			    }
			    // A real (non-scripted) tap on a link: tell the app, so it lets this navigation through.
			    if (ev.isTrusted && window.FermataAdBlock) {
			      var a = ev.target.closest ? ev.target.closest('a[href]') : null;
			      if (a) { try { FermataAdBlock.tap(a.href || ''); } catch (e) {} }
			    }
			  }, true);

			  document.addEventListener('submit', function (ev) {
			    if (ev.isTrusted && window.FermataAdBlock) { try { FermataAdBlock.tap('form'); } catch (e) {} }
			  }, true);

			  // Links that silently open a new tab to another site, only when they are overlays are handled
			  // above; ordinary target=_blank links are left alone so real links keep working.

			  // 3. Remove hijack overlays as soon as they appear.
			  function sweep(root) {
			    var list = (root.querySelectorAll ? root.querySelectorAll('a[href],iframe[src],div,span') : []);
			    for (var i = 0; i < list.length && i < 400; i++) {
			      if (isHijack(list[i])) list[i].remove();
			    }
			  }
			  var t = null;
			  new MutationObserver(function () {
			    if (t) return;
			    t = setTimeout(function () { t = null; sweep(document); }, 400);
			  }).observe(document.documentElement, {childList: true, subtree: true});

			  // 5. Random pop-ups: overlays that show up by themselves, while the user isn't touching anything.
			  var lastUser = -100000;
			  function touched() { lastUser = Date.now(); }
			  ['pointerdown', 'touchstart', 'touchend', 'mousedown', 'click', 'keydown', 'wheel'].forEach(function (t) {
			    document.addEventListener(t, function (ev) { if (ev.isTrusted) touched(); }, true);
			  });
			  window.addEventListener('blur', touched); // a tap inside an embedded player frame
			  try {
			    if (window.Notification) Notification.requestPermission = function () { return Promise.resolve('denied'); };
			  } catch (e) {}
			  var KEEP_RE = /cookie|consent|gdpr|privacy|captcha|turnstile|challenge|cloudflare|cf-|age-?gate|login|log-in|signin|sign-in|player|video|chat|cart|checkout|payment|search|menu|nav|toast|snackbar|load(ing|er)|spinner|preload|splash|lightbox|error|settings|quality|subtitle|caption|episode|resume|continue|still-?watching/i;
			  var POPUP_RE = /(^|[^a-z])(pop-?up|pop-?under|modal|overlay|interstitial|advert|adv|ads?|promo|sponsor|subscribe|newsletter|notification|push|install|offer|giveaway|banner)([^a-z]|$)/i;
			  function hostOf(u) { try { return new URL(u, location.href).hostname; } catch (e) { return ''; } }
			  function zOf(cs) { var z = parseInt(cs.zIndex, 10); return isNaN(z) ? 0 : z; }
			  function isRandomPopup(el) {
			    if (!el || el.nodeType !== 1 || !el.isConnected) return false;
			    if (el === document.body || el === document.documentElement) return false;
			    var tag = el.tagName;
			    if (tag !== 'DIV' && tag !== 'IFRAME' && tag !== 'SECTION' && tag !== 'ASIDE' && tag !== 'DIALOG') return false;
			    if (el.id && el.id.indexOf('__fermata') === 0) return false;
			    if (Date.now() - lastUser < 2500) return false;
			    var cs = getComputedStyle(el);
			    if (cs.display === 'none' || cs.visibility === 'hidden' || parseFloat(cs.opacity) < 0.1) return false;
			    if (cs.position !== 'fixed' && !(cs.position === 'absolute' && zOf(cs) >= 1000)) return false;
			    var r = el.getBoundingClientRect();
			    var area = (r.width * r.height) / (innerWidth * innerHeight);
			    if (!(area >= 0.12 || (r.width >= innerWidth * 0.5 && r.height >= 50))) return false;
			    if (el.querySelector('video,audio,canvas,object,embed')) return false;
			    var fs = document.fullscreenElement;
			    if (fs && (el === fs || el.contains(fs))) return false;
			    var meta = (el.id || '') + ' ' + (typeof el.className === 'string' ? el.className : '');
			    if (KEEP_RE.test(meta)) return false;
			    if (POPUP_RE.test(meta)) return true;
			    if (tag === 'IFRAME') return !!el.src && hostOf(el.src) !== location.hostname;
			    var f = el.querySelector('iframe[src]');
			    return !!f && hostOf(f.src) !== location.hostname;
			  }
			  function killPopup(el) {
			    try { el.remove(); } catch (e) {}
			    var b = document.body, h = document.documentElement;
			    if (b && b.style.overflow === 'hidden') b.style.removeProperty('overflow');
			    if (h && h.style.overflow === 'hidden') h.style.removeProperty('overflow');
			  }
			  function checkPopups(root) {
			    if (!root || root.nodeType !== 1) return;
			    if (isRandomPopup(root)) { killPopup(root); return; }
			    var list = root.querySelectorAll ? root.querySelectorAll('div,iframe,aside,section,dialog') : [];
			    for (var i = 0; i < list.length && i < 150; i++) {
			      if (isRandomPopup(list[i])) killPopup(list[i]);
			    }
			  }
			  var added = [], popTimer = null;
			  new MutationObserver(function (muts) {
			    for (var i = 0; i < muts.length && added.length < 200; i++) {
			      var n = muts[i].addedNodes;
			      for (var j = 0; j < n.length && added.length < 200; j++) if (n[j].nodeType === 1) added.push(n[j]);
			    }
			    if (popTimer || !added.length) return;
			    popTimer = setTimeout(function () {
			      var batch = added;
			      added = []; popTimer = null;
			      batch.forEach(checkPopups);
			      setTimeout(function () { batch.forEach(checkPopups); }, 1500); // styles may arrive late
			    }, 300);
			  }).observe(document.documentElement, {childList: true, subtree: true});

			  // 4. Hide empty ad containers.
			  var css = 'ins.adsbygoogle,.adsbygoogle,[id^="google_ads_iframe"],[id^="div-gpt-ad"],' +
			    '[data-ad-slot],[data-google-query-id],iframe[src*="doubleclick.net"],' +
			    'iframe[src*="googlesyndication.com"],iframe[src*="adsterra"],iframe[src*="exoclick"],' +
			    '.ad-banner,.adsbox,.ad-slot,.advert,.advertisement,#ad-banner,#ad_banner,' +
			    'a[href*="doubleclick.net"],a[href*="googleadservices.com"],' +
			    '[id^="google_ads"],[id^="aswift_"],[class*="popunder"],[class*="pop-under"],[id*="popunder"],' +
			    '[class*="ad-container"],[class*="adContainer"],[class*="sponsored-ad"],' +
			    '[id^="taboola-"],[id^="mgid_"],.OUTBRAIN,[data-widget-id^="mgid"],' +
			    'iframe[src*="popads"],iframe[src*="propeller"],iframe[src*="profitablegatecpm"],' +
			    'iframe[src*="highperformanceformat"],iframe[src*="effectivegatecpm"]{display:none!important}';
			  var st = document.createElement('style');
			  st.textContent = css;
			  (document.head || document.documentElement).appendChild(st);
			})();
			""";
}
