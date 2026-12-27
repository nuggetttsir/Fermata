package me.aap.fermata.addon.web;

import static me.aap.fermata.addon.web.FermataJsInterface.JS_DICTATE;
import static me.aap.fermata.addon.web.FermataJsInterface.JS_EVENT;
import static me.aap.fermata.addon.web.FermataJsInterface.JS_VOICE_CONTROL;

import android.content.Context;
import android.media.AudioManager;
import android.net.Uri;
import android.webkit.WebBackForwardList;
import android.webkit.WebHistoryItem;
import android.webkit.WebSettings;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import me.aap.fermata.ui.activity.CommandChain;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.TabVoiceCommand;
import me.aap.utils.log.Log;

/**
 * Voice control and dictation for the web pages (the web browser and YouTube):
 * <ul>
 *   <li>spoken commands (pause, skip 30 seconds, speed 1.5, volume up, scroll down, open a bookmark...)</li>
 *   <li>speech to text for the text field the user has tapped</li>
 * </ul>
 */
public final class WebVoice {
	private static final String SEARCH_URL = "https://www.google.com/search?q=";

	private static final Pattern PAUSE =
			Pattern.compile("^(?:pause|stop|hold on|wait)(?: the)?(?: video| playback| it| music)?$");
	private static final Pattern PLAY =
			Pattern.compile("^(?:play|resume|continue|unpause|start)(?: the)?(?: video| playback| it| music)?$");
	private static final String AMOUNT = "(?: ([a-z0-9]+))?(?: (seconds?|secs?|minutes?|mins?|hours?|hrs?))?$";
	private static final Pattern FORWARD = Pattern.compile("^(skip|jump|fast forward|forward|go forward|ahead|" +
			"skip ahead|skip forward|seek forward|jump ahead|jump forward)" + AMOUNT);
	private static final Pattern BACKWARD = Pattern.compile("^(rewind|back|backward|backwards|go back|skip back|" +
			"skip backward|skip backwards|seek back|seek backward|jump back|replay)" + AMOUNT);
	private static final Pattern SPEED = Pattern.compile(
			"^(?:playback )?speed(?: to| of)? ([a-z0-9. ]+?)(?: ?x| times)?$");
	private static final Pattern SPEED_NORMAL = Pattern.compile("^(?:normal|regular|default|original) speed$");
	private static final Pattern SPEED_DOUBLE = Pattern.compile("^(?:double|twice) speed$");
	private static final Pattern VOL_UP = Pattern.compile(
			"^(?:volume up|louder|raise volume|increase volume|turn it up|turn up|turn up the volume)$");
	private static final Pattern VOL_DOWN = Pattern.compile(
			"^(?:volume down|quieter|softer|lower volume|decrease volume|turn it down|turn down|" +
					"turn down the volume)$");
	private static final Pattern MUTE = Pattern.compile("^(?:mute|silence)(?: volume| sound)?$");
	private static final Pattern UNMUTE = Pattern.compile("^unmute(?: volume| sound)?$");
	private static final Pattern FULLSCREEN = Pattern.compile("^(?:go |enter )?full ?screen$|^maximi[sz]e$");
	private static final Pattern EXIT_FULLSCREEN = Pattern.compile(
			"^(?:exit|leave|quit) full ?screen$|^minimi[sz]e$|^(?:normal|small) screen$");
	private static final Pattern SCROLL = Pattern.compile("^(?:scroll|page) (up|down)$");
	private static final Pattern RELOAD = Pattern.compile("^(?:refresh|reload)(?: the)?(?: page)?$");
	private static final Pattern SEARCH = Pattern.compile("^(?:search|google|look up)(?: for)?(?: (.*))?$");
	private static final Pattern OPEN = Pattern.compile("^(?:open|go to|visit|navigate to|launch) (.+)$");
	private static final Pattern CLICK = Pattern.compile("^(?:click|tap|press|select|choose|play)(?: on)? (.+)$");
	private static final Pattern DOMAIN = Pattern.compile("^[a-z0-9-]+(?:\\.[a-z0-9-]+)+(?:/.*)?$");

	// Reading aloud
	private static final Pattern STOP_READING = Pattern.compile(
			"^(?:(?:stop|cancel) (?:reading|talking|speaking)|be quiet|quiet|shut up)$");
	private static final Pattern STOP_ANY = Pattern.compile("^(?:stop|cancel|enough)$");
	private static final Pattern READ_HEADLINES = Pattern.compile(
			"^(?:(?:read|list|tell me|what are)(?: me)?(?: (?:the|today's|these|all the))? " +
					"(?:headlines|top stories|stories|titles|search results|results|news)" +
					"(?: aloud| out loud| to me)?|what(?:'s| is) the (?:news|headlines))$");
	private static final Pattern READ_TITLE = Pattern.compile(
			"^(?:what(?:'s| is) (?:the )?(?:title|page title|video title|name of (?:this|the) (?:page|video|song))|" +
					"what(?:'s| is) (?:this|that) (?:page|video|song|track|site)|what(?:'s| is) playing|" +
					"what am i (?:watching|listening to|looking at)|(?:read|say)(?: me)? the title)" +
					"(?: of this (?:page|video))?$");
	private static final Pattern READ_PAGE = Pattern.compile(
			"^(?:(?:read|speak)(?: me)?(?: this| the| that)?(?: page| article| story| text| content| post)?" +
					"(?: aloud| out loud| to me)?|read it(?: aloud| out loud)?)$");

	// Bookmarks and history
	private static final Pattern BOOKMARK_ADD = Pattern.compile(
			"^(?:(?:add|create|make|save) (?:a )?bookmark|bookmark(?: this)?(?: page| site| video| it)?|" +
					"(?:add|save) (?:this|this page|this site|this video|it) (?:to|in) (?:my )?bookmarks)" +
					"(?: (?:as|called|named) (.+))?$");
	private static final Pattern BOOKMARK_REMOVE = Pattern.compile(
			"^(?:(?:remove|delete) (?:this |the |my )?bookmark(?: for this page)?|" +
					"(?:remove|delete) (?:this|this page|this site|this video|it) from (?:my )?bookmarks|" +
					"(?:remove|delete) (?:the )?bookmark (?:called |named )?(.+))$");
	private static final Pattern BOOKMARK_LIST = Pattern.compile(
			"^(?:(?:read|list|show|open|what are)(?: me)?(?: all)?(?: my| the)? bookmarks|" +
					"(?:what|which) bookmarks do i have|my bookmarks|bookmarks)(?: aloud| out loud)?$");
	private static final Pattern BOOKMARK_OPEN = Pattern.compile(
			"^(?:open|go to|visit|load) (?:my )?bookmark (?:called |named )?(.+)$");
	private static final Pattern HISTORY_LIST = Pattern.compile(
			"^(?:(?:read|list|show|open|what(?:'s| is| are))(?: me)?(?: my| the)?(?: recent| recently visited| last)? " +
					"(?:history|pages|sites)|(?:my )?(?:browsing )?history|where have i been)(?: aloud| out loud)?$");
	private static final Pattern HISTORY_GOTO = Pattern.compile(
			"^(?:go back to|back to|return to|reopen|open from history) (?:the )?(.+)$");
	private static final Pattern PREV_PAGE = Pattern.compile(
			"^(?:(?:go )?(?:to )?(?:the )?previous page|(?:go )?back a page)$");

	// ---------------------------------------------------------------------------------------------
	// Extra commands: picking by number, time jumps, loop, captions, quality, sleep timer, zoom...
	// ---------------------------------------------------------------------------------------------

	private static final String IDX = "(\\d{1,2}(?:st|nd|rd|th)?|(?:twenty|thirty)[ -](?:one|two|three|four|five|six|seven|eight|nine)|[a-z]+)";
	private static final String NOUN = "(?:(?:result|number|link|video|item|option|choice|headline|story|no|#) ?)";
	private static final String NOUN_AFTER = "(?: (?:result|link|video|item|one|option|headline|story))?";
	private static final Pattern PICK1 = Pattern.compile(
			"^(?:open|click|tap|select|choose|play|watch|go to|press)(?: on)?(?: the)? " + NOUN + "*" + IDX + NOUN_AFTER + "$");
	private static final Pattern PICK2 = Pattern.compile("^(?:the )?" + NOUN + "+" + IDX + "$");
	private static final Pattern PICK3 = Pattern.compile(
			"^(?:the )?" + IDX + " (?:result|link|video|item|one|option|headline|story)$");
	private static final Pattern NEXT_RESULT = Pattern.compile("^(?:next|following) (?:result|link|item|headline|story)$");
	private static final Pattern PREV_RESULT = Pattern.compile(
			"^(?:previous|prior) (?:result|link|item|headline|story)$");
	private static final Pattern OPEN_IT = Pattern.compile(
			"^(?:open|select|click|choose|watch)(?: it| that| this| this one| that one| the selected one| " +
					"the highlighted one)$|^(?:open|select|choose)$");
	private static final Pattern SHOW_NUMBERS = Pattern.compile(
			"^(?:(?:show|display|turn on|add|give me)(?: the)? (?:numbers|labels|number labels|link numbers|" +
					"numbered links|result numbers)|number(?: the)? (?:links|results|videos|items)|" +
					"label(?: the)? (?:links|results))$");
	private static final Pattern HIDE_NUMBERS = Pattern.compile(
			"^(?:hide|remove|clear|turn off|stop showing)(?: the)? (?:numbers|labels|number labels|link numbers|" +
					"numbered links|result numbers)$");

	private static final Pattern RESTART = Pattern.compile(
			"^(?:restart|start over|start again|(?:play )?from the (?:start|beginning)|" +
					"(?:go|jump|skip|seek) to (?:the )?(?:start|beginning))(?: of (?:the |this )?(?:video|song|track))?$|" +
					"^restart (?:the |this )?(?:video|song|track)$");
	private static final Pattern GOTO_TIME = Pattern.compile(
			"^(?:go to|jump to|skip to|seek to|seek|move to|fast forward to|rewind to|start at|play from|play at)" +
					"(?: the)?(?: (?:minute|time|timestamp|mark))? (.+)$");
	private static final Pattern LOOP_ON = Pattern.compile(
			"^(?:(?:turn|switch|set|put)(?: the)? )?(?:(?:loop|looping|repeat)(?: mode)? on|" +
					"loop(?: this| the| it)?(?: video| song| track)?|repeat(?: this| the| it)?(?: video| song| track)?|" +
					"(?:turn|switch|set) on (?:loop|looping|repeat))$");
	private static final Pattern LOOP_OFF = Pattern.compile(
			"^(?:(?:turn|switch|set)(?: the)? )?(?:(?:loop|looping|repeat)(?: mode)? off|" +
					"(?:turn|switch|set) off (?:loop|looping|repeat)|" +
					"(?:stop|no|don't|do not) (?:loop|looping|repeat|repeating)(?: this| the| it)?(?: video| song| track)?)$");
	private static final Pattern SLEEP_AFTER = Pattern.compile(
			"^(?:stop|pause|sleep|turn off|shut off)(?: the)?(?: video| playback| music| it)? (?:in|after|for) (.+)$");
	private static final Pattern SLEEP_TIMER = Pattern.compile(
			"^(?:(?:set|start) )?(?:a |the )?(?:sleep )?timer(?: for| of)? (.+)$");
	private static final Pattern SLEEP_CANCEL = Pattern.compile(
			"^(?:cancel|stop|clear|turn off|remove|disable)(?: the| my)?(?: sleep)? timer$|" +
					"^(?:cancel|stop|clear)(?: the)? sleep(?: timer)?$");

	private static final Pattern SKIP_AD = Pattern.compile(
			"^skip(?: the| this| that)?(?: ad| ads| advert| advertisement| commercial)$");
	private static final Pattern CAPTIONS = Pattern.compile(
			"^(?:(?:turn|switch|set) )?(?:(on|off) )?(?:closed )?(?:captions?|subtitles?|cc)(?: (on|off))?$|" +
					"^(?:(enable|disable|show|hide) )(?:the )?(?:closed )?(?:captions?|subtitles?|cc)$");
	private static final Pattern QUALITY = Pattern.compile(
			"^(?:(?:set|change|switch)(?: the)?(?: video)? )?(?:quality|resolution)(?: to| at)? (.+)$");
	private static final Pattern LIKE = Pattern.compile(
			"^(?:(?:give (?:it|this|the video) a )?(?:like|thumbs? up)|like (?:this|the|it)(?: video| song)?)$");
	private static final Pattern UNLIKE = Pattern.compile(
			"^(?:unlike|remove (?:the |my )?like|undo (?:the |my )?like)(?: this| it| the video| this video)?$");
	private static final Pattern WATCH_LATER = Pattern.compile(
			"^(?:(?:save|add)(?: this| the| it)?(?: video)?(?: to| for| in)?(?: my| the)? watch ?later" +
					"(?: list| playlist)?|watch ?later|save (?:it |this |the video )?for later)$");
	private static final Pattern NEXT_VIDEO = Pattern.compile("^next video$");
	private static final Pattern PREV_VIDEO = Pattern.compile("^(?:previous|last) video$");

	private static final Pattern SCROLL_EDGE = Pattern.compile(
			"^(?:(?:scroll|go|jump)(?: all the way)?(?: back)?(?: to)?(?: the)? (top|bottom)(?: of (?:the )?page)?|" +
					"(?:back )?to the (top|bottom)|(top|bottom) of (?:the )?page)$");
	private static final Pattern GO_HOME = Pattern.compile(
			"^(?:(?:go|take me|navigate)(?: to)?(?: the| my)? )?(?:home ?page|home|start page)$");
	private static final Pattern STOP_LOADING = Pattern.compile(
			"^(?:stop|cancel)(?: the)?(?: page)?(?: loading| reloading)$|^stop the page$");
	private static final Pattern ZOOM = Pattern.compile(
			"^zoom (in|out)(?: a (?:bit|little))?$|^(?:make )?(?:the )?(?:text|page|it) (bigger|larger|smaller)$|" +
					"^(?:reset|default|normal) zoom$|^zoom (?:reset|normal)$");
	private static final Pattern DESKTOP = Pattern.compile(
			"^(?:(?:turn|switch|set|enable|disable|request|use|stop using)(?: to)?(?: the)? )?(?:(on|off) )?" +
					"desktop(?: mode| site| version| view)(?: (on|off))?$");
	private static final Pattern MOBILE_MODE = Pattern.compile(
			"^(?:(?:switch|go|turn) (?:to|back to) )?(?:mobile|phone) (?:mode|site|version|view)$");
	private static final Pattern FIND = Pattern.compile(
			"^(?:find(?: on| in)?(?: the| this)? page|search (?:the |this )?page for|find)(?: for)? (.+)$");
	private static final Pattern FIND_NEXT = Pattern.compile(
			"^(?:next (?:match|find|hit|occurrence)|find next)$");
	private static final Pattern FIND_PREV = Pattern.compile(
			"^(?:(?:previous|last|prior) (?:match|find|hit|occurrence)|find (?:previous|prev))$");
	private static final Pattern FIND_CLEAR = Pattern.compile(
			"^(?:clear|stop|cancel|end|exit|close|remove)(?: the| my)? " +
					"(?:find(?:ing)?|matches|highlights?|find on page|page search)$");
	private static final Pattern NEXT_PAGE = Pattern.compile("^(?:go to )?(?:the )?next page$");
	private static final Pattern LOAD_MORE = Pattern.compile(
			"^(?:(?:load|show|see|view|get) more(?: results| stories| videos| items| posts| comments)?|more results)$");

	private WebVoice() {
	}

	// ---------------------------------------------------------------------------------------------
	// Page scripts
	// ---------------------------------------------------------------------------------------------

	/**
	 * Speech to text: a small mic appears by the text field the user taps, and what is said is typed
	 * into it. A search field is searched right away. Safe to run twice.
	 */
	private static final String DICTATION_JS = """
			(function () {
			  if (window.__fermataDict) return;
			  var target = null, mic = null, msgEl = null, hideT = null, posT = null;
			  var api = window.__fermataDict = {lastMic: 0};

			  function isField(el) {
			    if (!el || el.nodeType !== 1) return false;
			    if (el.tagName === 'TEXTAREA') return !el.readOnly && !el.disabled;
			    if (el.tagName === 'INPUT') {
			      var t = (el.type || 'text').toLowerCase();
			      if (['text', 'search', 'email', 'url', 'tel', ''].indexOf(t) < 0) return false;
			      return !el.readOnly && !el.disabled;
			    }
			    return !!el.isContentEditable;
			  }
			  function searchLike(el) {
			    var t = (el.type || '').toLowerCase();
			    if (t === 'search') return true;
			    if ((el.getAttribute('role') || '').toLowerCase() === 'searchbox') return true;
			    var s = [el.name, el.id, el.className, el.getAttribute('aria-label'), el.placeholder]
			      .join(' ').toLowerCase();
			    if (s.indexOf('search') >= 0 || (' ' + s + ' ').indexOf(' q ') >= 0) return true;
			    var f = el.form;
			    return !!f && ((f.getAttribute('role') || '') === 'search' ||
			      (f.action || '').toLowerCase().indexOf('search') >= 0 ||
			      (f.className + '').toLowerCase().indexOf('search') >= 0);
			  }
			  function submit(el) {
			    var f = el.form;
			    if (f) {
			      try { if (f.requestSubmit) f.requestSubmit(); else f.submit(); }
			      catch (e) { try { f.submit(); } catch (e2) {} }
			      return;
			    }
			    ['keydown', 'keypress', 'keyup'].forEach(function (t) {
			      el.dispatchEvent(new KeyboardEvent(t, {key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true}));
			    });
			  }
			  function ensureMsg() {
			    if (msgEl && msgEl.isConnected) return msgEl;
			    if (!document.body) return null;
			    msgEl = document.createElement('div');
			    msgEl.id = '__fermataDictMsg';
			    msgEl.style.cssText = 'position:fixed;left:50%;bottom:190px;transform:translateX(-50%);' +
			      'max-width:80%;background:rgba(0,0,0,0.85);color:#fff;padding:10px 16px;border-radius:8px;' +
			      'font-size:18px;z-index:2147483647;display:none;text-align:center;pointer-events:none;';
			    document.body.appendChild(msgEl);
			    return msgEl;
			  }
			  function hideMic() {
			    if (mic) mic.style.display = 'none';
			    if (posT) { clearInterval(posT); posT = null; }
			  }
			  function place() {
			    if (!mic || !target || !target.isConnected) { hideMic(); return; }
			    var r = target.getBoundingClientRect();
			    if (r.width < 40 || r.bottom < 0 || r.top > innerHeight) { mic.style.display = 'none'; return; }
			    var s = 44;
			    var left = Math.min(r.right - s, innerWidth - s - 4);
			    var top = r.bottom + 4;
			    if (top + s > innerHeight - 2) top = r.top - s - 4;
			    mic.style.left = Math.max(2, left) + 'px';
			    mic.style.top = Math.max(2, top) + 'px';
			    mic.style.display = 'block';
			  }
			  function showMic(el) {
			    if (!document.body) return;
			    clearTimeout(hideT);
			    if (!mic || !mic.isConnected) {
			      mic = document.createElement('button');
			      mic.id = '__fermataMic';
			      mic.type = 'button';
			      mic.setAttribute('aria-label', 'Dictate');
			      mic.textContent = '\\uD83C\\uDFA4';
			      mic.style.cssText = 'position:fixed;width:44px;height:44px;border-radius:22px;border:0;' +
			        'background:#2e7d32;color:#fff;font-size:22px;z-index:2147483647;padding:0;display:none;' +
			        'box-shadow:0 2px 6px rgba(0,0,0,0.4);';
			      mic.addEventListener('mousedown', function (e) {
			        e.preventDefault();
			        api.lastMic = Date.now();
			        clearTimeout(hideT);
			      }, true);
			      mic.addEventListener('touchstart', function () {
			        api.lastMic = Date.now();
			        clearTimeout(hideT);
			      }, {passive: true, capture: true});
			      mic.addEventListener('click', function (e) {
			        e.preventDefault();
			        e.stopPropagation();
			        api.lastMic = Date.now();
			        __EVENT_CALL__;
			      }, true);
			      document.body.appendChild(mic);
			    }
			    target = el;
			    place();
			    if (!posT) posT = setInterval(place, 400);
			  }

			  api.msg = function (t, ms) {
			    var m = ensureMsg();
			    if (!m) return;
			    m.textContent = t;
			    m.style.display = 'block';
			    clearTimeout(m._t);
			    m._t = setTimeout(function () { m.style.display = 'none'; }, ms || 4000);
			  };
			  api.busy = function (b) {
			    var c = b ? '#1a73e8' : '#2e7d32';
			    if (mic) mic.style.background = c;
			    var g = document.getElementById('__fermataVoiceBtn');
			    if (g) g.style.background = c;
			  };
			  api.insert = function (text) {
			    var el = target;
			    if (!el || !el.isConnected) el = document.activeElement;
			    if (!el || !isField(el)) { api.msg('Tap a text field first'); return false; }
			    try { el.focus(); } catch (e) {}
			    var sl = searchLike(el);
			    if (el.isContentEditable) {
			      if (sl) document.execCommand('selectAll', false, null);
			      if (!document.execCommand('insertText', false, text)) {
			        el.textContent = (sl ? '' : el.textContent + ' ') + text;
			        el.dispatchEvent(new InputEvent('input', {bubbles: true, data: text, inputType: 'insertText'}));
			      }
			    } else {
			      var proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
			      var set = Object.getOwnPropertyDescriptor(proto, 'value').set;
			      var cur = el.value || '';
			      var v = text;
			      if (!sl && cur) {
			        var a = (typeof el.selectionStart === 'number') ? el.selectionStart : cur.length;
			        var b = (typeof el.selectionEnd === 'number') ? el.selectionEnd : cur.length;
			        var pre = cur.substring(0, a);
			        v = pre + ((pre && pre.charAt(pre.length - 1) !== ' ') ? ' ' : '') + text + cur.substring(b);
			      }
			      set.call(el, v);
			      el.dispatchEvent(new InputEvent('input', {bubbles: true, data: text, inputType: 'insertText'}));
			      el.dispatchEvent(new Event('change', {bubbles: true}));
			      try { el.setSelectionRange(v.length, v.length); } catch (e) {}
			    }
			    api.msg('Typed: ' + text, 2500);
			    if (sl) setTimeout(function () { submit(el); }, 250);
			    return true;
			  };

			  document.addEventListener('focusin', function (e) {
			    if (isField(e.target)) showMic(e.target);
			  }, true);
			  document.addEventListener('focusout', function () {
			    clearTimeout(hideT);
			    hideT = setTimeout(function () {
			      if (Date.now() - api.lastMic > 1500 && !isField(document.activeElement)) hideMic();
			    }, 700);
			  }, true);
			  if (isField(document.activeElement)) showMic(document.activeElement);
			})();
			""";

	/** The floating mic of the web browser pages: starts the voice control. */
	private static final String BUTTON_JS = """
			(function () {
			  function ensure() {
			    if (document.getElementById('__fermataVoiceBtn') || !document.body) return;
			    var b = document.createElement('button');
			    b.id = '__fermataVoiceBtn';
			    b.type = 'button';
			    b.setAttribute('aria-label', 'Voice control');
			    b.textContent = '\\uD83C\\uDFA4';
			    b.style.cssText = 'position:fixed;right:12px;bottom:90px;width:52px;height:52px;border-radius:26px;' +
			      'border:0;background:#2e7d32;color:#fff;font-size:24px;z-index:2147483647;opacity:0.6;padding:0;';
			    b.addEventListener('mousedown', function (e) { e.preventDefault(); }, true);
			    b.addEventListener('click', function (e) {
			      e.preventDefault();
			      e.stopPropagation();
			      if (window.__fermataDict) window.__fermataDict.lastMic = Date.now();
			      __EVENT_CALL__;
			    }, true);
			    document.body.appendChild(b);
			  }
			  ensure();
			  if (!window.__fermataVoiceBtnT) window.__fermataVoiceBtnT = setInterval(ensure, 3000);
			})();
			""";

	/** Clicks the best match of the spoken words among the links and buttons of the page. */
	private static final String CLICK_JS = """
			(function (spoken) {
			  function norm(s) {
			    return String(s || '').toLowerCase().normalize('NFC')
			      .replace(/[^\\p{L}\\p{M}\\p{N}\\s]/gu, ' ').replace(/\\s+/g, ' ').trim();
			  }
			  function words(s) { var n = norm(s); return n ? n.split(' ') : []; }
			  var q = words(spoken);
			  if (!q.length) return JSON.stringify({ok: false});
			  var list = document.querySelectorAll(
			    'a[href],button,[role=button],[role=link],input[type=submit],input[type=button],summary');
			  var best = null, bestScore = 0;
			  for (var i = 0; i < list.length; i++) {
			    var el = list[i];
			    if (!el.getClientRects().length) continue;
			    var t = words([el.getAttribute('aria-label'), el.getAttribute('title'), el.textContent,
			      el.value, el.getAttribute('alt')].join(' '));
			    if (!t.length) continue;
			    var hit = 0;
			    for (var a = 0; a < q.length; a++) {
			      for (var b = 0; b < t.length; b++) {
			        if (t[b] === q[a] || (q[a].length >= 3 && t[b].indexOf(q[a]) === 0)) { hit++; break; }
			      }
			    }
			    var s = hit / q.length;
			    if (s === 1 && t.length > q.length) s = 0.95 - Math.min(0.2, (t.length - q.length) * 0.01);
			    if (s > bestScore) { best = el; bestScore = s; }
			  }
			  if (!best || bestScore < 0.6) return JSON.stringify({ok: false});
			  try { best.scrollIntoView({block: 'center'}); } catch (e) {}
			  best.click();
			  return JSON.stringify({ok: true});
			})(__SPOKEN__);
			""";

	public static void injectDictation(FermataWebView web) {
		web.evaluateJavascript(DICTATION_JS.replace("__EVENT_CALL__", JS_EVENT + "(" + JS_DICTATE + ", null)"), null);
	}

	public static void injectButton(FermataWebView web) {
		web.evaluateJavascript(BUTTON_JS.replace("__EVENT_CALL__", JS_EVENT + "(" + JS_VOICE_CONTROL + ", null)"),
				null);
	}

	// ---------------------------------------------------------------------------------------------
	// Listening
	// ---------------------------------------------------------------------------------------------

	/** Listens for a command and runs it. */
	public static void control(FermataWebView web) {
		listen(web, text -> {
			Log.d("Voice command: ", text);
			runText(web, text, false, null, t -> run(web, t, false));
		});
	}

	// ---------------------------------------------------------------------------------------------
	// Several commands in a row
	// ---------------------------------------------------------------------------------------------

	private static final Pattern CONNECTOR = Pattern.compile("\\s+(?:and then|then|and)\\s+");

	/**
	 * Runs what was said: one command or several, one after another ("pause and then scroll down",
	 * "open cnn.com and search for weather"). A tab switch takes the rest of the sentence with it
	 * (see {@link TabVoiceCommand}).
	 *
	 * @param extraKnown tells whether a text is one of the commands that only the caller knows (YouTube's)
	 * @param single     runs one command; false if it's not a command
	 */
	public static void runText(FermataWebView web, String spoken, boolean youtube,
														 Predicate<String> extraKnown, Predicate<String> single) {
		String t = clean(spoken);
		if (t.isEmpty()) return;
		List<String> parts = new ArrayList<>();
		if (TabVoiceCommand.parse(t) != null) {
			parts.add(t);
		} else {
			for (String p : CommandChain.split(t)) parts.addAll(split(web, p, youtube, extraKnown));
		}
		runParts(web, parts, 0, single);
		// "play" starts the video again: there is nothing left to listen for after it - the same as
		// in the voice control of the app
		if (isPlayCommand(t)) MainActivityDelegate.get(web.getContext()).finishVoiceControl();
	}

	/** "play", "play the video", "resume", "continue", "unpause" and the like: the video is to go on. */
	public static boolean isPlayCommand(String spoken) {
		return PLAY.matcher(clean(spoken)).matches();
	}

	private static void runParts(FermataWebView web, List<String> parts, int i, Predicate<String> single) {
		if (i >= parts.size()) return;
		String p = parts.get(i);
		boolean pickNext = (i + 1 < parts.size()) && CommandChain.isPick(parts.get(i + 1));
		boolean search = pickNext && p.matches("(?:search|google|look up)\\b.*");

		Runnable run = () -> {
			if (!single.test(p)) {
				show(web, "Didn't understand: " + p, 4000);
				speak(web, "Sorry, I didn't understand");
				return;
			}
			if (i + 1 >= parts.size()) return;
			Runnable next = () -> runParts(web, parts, i + 1, single);
			// Give this command time to take effect (a page to load...) before the next one
			if (pickNext) web.postDelayed(() -> whenResults(web, search, next, 0, 0), 500);
			else web.postDelayed(() -> afterLoad(web, next, 0), 900);
		};

		// Before the very first pick the results may still be loading too
		if ((i == 0) && CommandChain.isPick(p)) whenResults(web, false, () -> runPick(web, parts, single), 0, 0);
		// Mark the links that are already here, so they are not taken for the results of the search
		else if (search) web.evaluateJavascript(MARK_OLD_JS, r -> run.run());
		else run.run();
	}

	/** The first command picks a result, and the results are there now. */
	private static void runPick(FermataWebView web, List<String> parts, Predicate<String> single) {
		if (!single.test(parts.get(0))) return;
		if (parts.size() > 1) web.postDelayed(() -> afterLoad(web,
				() -> runParts(web, parts, 1, single), 0), 900);
	}

	private static final String MARK_OLD_JS =
			"document.querySelectorAll('a[href]').forEach(function (a) { a.__fermataOld = true; });";

	private static final String RESULTS_JS = """
			(function (search) {
			  var yt = /(^|\\.)youtube\\.com$/.test(location.hostname);
			  if (search && yt && location.pathname !== '/results') return false;
			  var l = document.querySelectorAll(yt ? 'a[href*="/watch?"],a[href*="/shorts/"]' : 'a[href]');
			  for (var i = 0; i < l.length; i++) {
			    if (!l[i].__fermataOld && l[i].getClientRects().length &&
			        !l[i].closest('.html5-video-player,#player,ytm-player')) return true;
			  }
			  return false;
			})(__SEARCH__)""";

	/**
	 * Runs r as soon as the results are on the page: seen twice in a row, since they appear bit by
	 * bit. Gives up after 30 seconds rather than clicking the wrong thing.
	 */
	private static void whenResults(FermataWebView web, boolean search, Runnable r, int seen, int n) {
		web.evaluateJavascript(RESULTS_JS.replace("__SEARCH__", String.valueOf(search)), res -> {
			// A page that never reports being fully loaded is not waited for longer than 5 seconds
			boolean ready = "true".equals(res) && ((web.getProgress() >= 100) || (n >= 20));
			if (ready && (seen >= 1)) r.run();
			else if (n >= 120) say(web, "The results didn't load");
			else web.postDelayed(() -> whenResults(web, search, r, ready ? seen + 1 : 0, n + 1), 250);
		});
	}

	private static void afterLoad(FermataWebView web, Runnable r, int n) {
		if ((web.getProgress() >= 100) || (n >= 32)) web.postDelayed(r, 400);
		else web.postDelayed(() -> afterLoad(web, r, n + 1), 250);
	}

	/**
	 * Splits "a and b" only where both sides are commands, so that "search for cats and dogs" stays one.
	 */
	private static List<String> split(FermataWebView web, String t, boolean youtube,
																											Predicate<String> extraKnown) {
		List<String> out = new ArrayList<>();
		// A tab switch takes everything that follows
		if (TabVoiceCommand.parse(t) != null) {
			out.add(t);
			return out;
		}

		Matcher m = CONNECTOR.matcher(t);
		while (m.find()) {
			String left = t.substring(0, m.start()).trim();
			String right = t.substring(m.end()).trim();
			if (left.isEmpty() || right.isEmpty()) continue;
			if (isKnown(web, left, youtube, extraKnown) && isKnown(web, right, youtube, extraKnown)) {
				out.add(left);
				out.addAll(split(web, right, youtube, extraKnown));
				return out;
			}
		}

		out.add(t);
		return out;
	}

	/** Tells whether the text is a command of the page, without running it. */
	public static boolean isCommand(FermataWebView web, String spoken, boolean youtube,
																	Predicate<String> extraKnown) {
		String t = clean(spoken);
		return !t.isEmpty() && isKnown(web, t, youtube, extraKnown);
	}

	/** Tells whether the (cleaned) text is a command that run() or the caller handles. */
	private static boolean isKnown(FermataWebView web, String t, boolean youtube,
																				 Predicate<String> extraKnown) {
		if ((extraKnown != null) && extraKnown.test(t)) return true;
		if (TabVoiceCommand.parse(t) != null) return true;
		if (MainActivityDelegate.get(web.getContext()).isGlobalVoiceCommand(t)) return true;
		if (extra(null, t, youtube, false)) return true;
		return STOP_READING.matcher(t).matches() || READ_HEADLINES.matcher(t).matches() ||
				READ_TITLE.matcher(t).matches() || READ_PAGE.matcher(t).matches() ||
				BOOKMARK_ADD.matcher(t).matches() || BOOKMARK_REMOVE.matcher(t).matches() ||
				BOOKMARK_LIST.matcher(t).matches() || BOOKMARK_OPEN.matcher(t).matches() ||
				HISTORY_LIST.matcher(t).matches() || PREV_PAGE.matcher(t).matches() ||
				HISTORY_GOTO.matcher(t).matches() || PAUSE.matcher(t).matches() ||
				PLAY.matcher(t).matches() || FORWARD.matcher(t).matches() ||
				BACKWARD.matcher(t).matches() || SPEED.matcher(t).matches() ||
				SPEED_NORMAL.matcher(t).matches() || SPEED_DOUBLE.matcher(t).matches() ||
				VOL_UP.matcher(t).matches() || VOL_DOWN.matcher(t).matches() ||
				MUTE.matcher(t).matches() || UNMUTE.matcher(t).matches() ||
				EXIT_FULLSCREEN.matcher(t).matches() || FULLSCREEN.matcher(t).matches() ||
				SCROLL.matcher(t).matches() || RELOAD.matcher(t).matches() ||
				(!youtube && (SEARCH.matcher(t).matches() || OPEN.matcher(t).matches() ||
						CLICK.matcher(t).matches()));
	}

	/** Listens and types what is said into the selected text field. */
	public static void dictate(FermataWebView web) {
		listen(web, text -> {
			Log.d("Dictation: ", text);
			// "cats and then click the first video" is a search followed by a command, not just text
			List<String> parts = CommandChain.split(text);
			if (parts.size() > 1) {
				String q = parts.get(0);
				if (!clean(q).startsWith("search")) parts.set(0, "search " + q);
				var f = MainActivityDelegate.get(web.getContext()).getActiveMainActivityFragment();
				if ((f != null) && f.runVoiceText(String.join(" and then ", parts))) return;
			}
			web.evaluateJavascript("window.__fermataDict && window.__fermataDict.insert(" +
					JSONObject.quote(text) + ");", null);
		});
	}

	private static void listen(FermataWebView web, Consumer<String> consumer) {
		web.post(() -> {
			MainActivityDelegate a = MainActivityDelegate.get(web.getContext());
			a.getMediaSessionCallback().reassertFocus();
			WebSpeech.stop(); // or the microphone would hear it
			// The listening goes on, an utterance after another, until "stop listening" is said;
			// the app shows that it's listening with its pill. The commands go to the tab shown at
			// the moment: the voice control started here works on the other tabs as well (e.g. after
			// switching from the browser to YouTube and back)
			a.startSpeechRecognizer(null, false, q -> {
				if ((q == null) || q.isEmpty() || q.get(0).isBlank()) return;
				consumer.accept(q.get(0));
			}, true);
		});
	}

	public static void say(FermataWebView web, String text) {
		say(web, text, 4000);
	}

	private static void say(FermataWebView web, String text, int ms) {
		show(web, text, ms);
		speak(web, text);
	}

	/** Shows the message on the page, without saying it. */
	private static void show(FermataWebView web, String text, int ms) {
		web.evaluateJavascript("window.__fermataDict && window.__fermataDict.msg(" + JSONObject.quote(text) +
				", " + ms + ");", null);
	}

	// ---------------------------------------------------------------------------------------------
	// Commands
	// ---------------------------------------------------------------------------------------------

	/** Lower case, without the leading "ok", "hey", "please" and the trailing punctuation. */
	public static String clean(String spoken) {
		if (spoken == null) return "";
		String t = spoken.toLowerCase(Locale.ROOT).trim().replaceAll("[.!?,]+$", "").trim();
		t = t.replaceAll("^(?:(?:ok|okay|hey|please)[ ,]+)+", "").trim();
		return t.replaceAll("\\s+", " ");
	}

	/**
	 * Runs a spoken command.
	 *
	 * @param youtube the YouTube page: its own commands (search, select a video) are handled by the caller
	 * @return false if it's not a command
	 */
	public static boolean run(FermataWebView web, String spoken, boolean youtube) {
		String t = clean(spoken);
		if (t.isEmpty()) return false;
		Matcher m;

		// "YouTube tab", "Browser tab", "Internet tab" (+ whatever is said after them)
		MainActivityDelegate app = MainActivityDelegate.get(web.getContext());
		if (TabVoiceCommand.run(app, t)) return true;

		// The commands of the whole app: "play favorites", "show current track",
		// "play favorites jazz", "find YouTube cats", "chat ..."
		if (app.runGlobalVoiceCommand(t)) return true;

		if (STOP_READING.matcher(t).matches() || (STOP_ANY.matcher(t).matches() && WebSpeech.isSpeaking())) {
			WebSpeech.stop();
			return true;
		}
		if (READ_HEADLINES.matcher(t).matches()) {
			readHeadlines(web, youtube);
			return true;
		}
		if (READ_TITLE.matcher(t).matches()) {
			readTitle(web);
			return true;
		}
		if (READ_PAGE.matcher(t).matches()) {
			readPage(web);
			return true;
		}

		// Numbers, time jumps, loop, captions, quality, zoom, find on page...
		if (extra(web, t, youtube, true)) return true;
		if ((m = BOOKMARK_ADD.matcher(t)).matches()) {
			addBookmark(web, m.group(1));
			return true;
		}
		if ((m = BOOKMARK_REMOVE.matcher(t)).matches()) {
			removeBookmark(web, m.group(1));
			return true;
		}
		if (BOOKMARK_LIST.matcher(t).matches()) {
			listBookmarks(web);
			return true;
		}
		if ((m = BOOKMARK_OPEN.matcher(t)).matches()) {
			openBookmark(web, m.group(1).trim());
			return true;
		}
		if (HISTORY_LIST.matcher(t).matches()) {
			listHistory(web);
			return true;
		}
		if (PREV_PAGE.matcher(t).matches()) {
			if (web.canGoBack()) web.goBack();
			else say(web, "Nothing to go back to");
			return true;
		}
		if ((m = HISTORY_GOTO.matcher(t)).matches()) {
			goToHistory(web, m.group(1).trim());
			return true;
		}

		if (PAUSE.matcher(t).matches()) {
			media(web, "v.pause();", "Paused");
		} else if (PLAY.matcher(t).matches()) {
			media(web, "var p = v.play(); if (p && p.catch) p.catch(function () {});", "Playing");
		} else if ((m = FORWARD.matcher(t)).matches() && seek(web, m, 1)) {
			return true;
		} else if ((m = BACKWARD.matcher(t)).matches() && seek(web, m, -1)) {
			return true;
		} else if ((m = SPEED.matcher(t)).matches() && speed(web, m.group(1))) {
			return true;
		} else if (SPEED_NORMAL.matcher(t).matches()) {
			setSpeed(web, 1);
		} else if (SPEED_DOUBLE.matcher(t).matches()) {
			setSpeed(web, 2);
		} else if (VOL_UP.matcher(t).matches()) {
			volume(web, AudioManager.ADJUST_RAISE);
		} else if (VOL_DOWN.matcher(t).matches()) {
			volume(web, AudioManager.ADJUST_LOWER);
		} else if (MUTE.matcher(t).matches()) {
			volume(web, AudioManager.ADJUST_MUTE);
		} else if (UNMUTE.matcher(t).matches()) {
			volume(web, AudioManager.ADJUST_UNMUTE);
		} else if (EXIT_FULLSCREEN.matcher(t).matches()) {
			FermataChromeClient c = web.getWebChromeClient();
			// The user's choice: the player must not put the full screen back by itself
			if ((c != null) && c.isFullScreen()) c.userExitFullScreen();
			else web.evaluateJavascript("if (document.fullscreenElement) document.exitFullscreen();", null);
		} else if (FULLSCREEN.matcher(t).matches()) {
			fullScreen(web, youtube);
		} else if ((m = SCROLL.matcher(t)).matches()) {
			double d = "down".equals(m.group(1)) ? 0.8 : -0.8;
			web.evaluateJavascript("window.scrollBy(0, " + d + " * window.innerHeight);", null);
		} else if (RELOAD.matcher(t).matches()) {
			web.reload();
		} else if (!youtube && (m = SEARCH.matcher(t)).matches()) {
			String q = (m.group(1) == null) ? "" : m.group(1).trim();
			if (q.isEmpty()) say(web, "Say what to search for");
			else if (t.startsWith("search")) siteSearch(web, q, true); // the search bar of this site, or Google
			else web.loadUrl(SEARCH_URL + Uri.encode(q));
		} else if (!youtube && (m = OPEN.matcher(t)).matches()) {
			open(web, m.group(1).trim());
		} else if (!youtube && (m = CLICK.matcher(t)).matches()) {
			click(web, m.group(1).trim(), false);
		} else {
			return false;
		}

		return true;
	}

	/** Runs the script with v = the video that is playing, or else the biggest one. */
	private static void media(FermataWebView web, String body, String done) {
		String js = """
				(function () {
				  function vids(w, out) {
				    try {
				      var d = w.document, l = d.querySelectorAll('video');
				      for (var i = 0; i < l.length; i++) out.push(l[i]);
				      var f = d.querySelectorAll('iframe');
				      for (var j = 0; j < f.length; j++) {
				        try { if (f[j].contentWindow && f[j].contentWindow.document) vids(f[j].contentWindow, out); }
				        catch (e) {}
				      }
				    } catch (e) {}
				    return out;
				  }
				  var all = vids(window, []), v = null, best = -1;
				  for (var i = 0; i < all.length; i++) {
				    var r = all[i].getBoundingClientRect();
				    var s = (all[i].paused ? 0 : 1e9) + r.width * r.height;
				    if (s > best) { best = s; v = all[i]; }
				  }
				  if (!v) return 'none';
				  __BODY__
				  return 'ok';
				})()""".replace("__BODY__", body);
		web.evaluateJavascript(js, r -> {
			if ((r != null) && r.contains("none")) say(web, "No video found");
			else if (done != null) say(web, done, 2000);
		});
	}

	private static boolean seek(FermataWebView web, Matcher m, int dir) {
		String key = m.group(1);
		String num = m.group(2);
		String unit = m.group(3);
		int n = (num == null) ? -1 : number(num);
		if ((num != null) && (n < 0)) return false;

		if (n < 0) {
			if (unit != null) return false;
			if ("back".equals(key) || "go back".equals(key)) {
				if (web.canGoBack()) web.goBack();
				else say(web, "Nothing to go back to");
				return true;
			}
			if (("forward".equals(key) || "go forward".equals(key)) && web.canGoForward()) {
				web.goForward();
				return true;
			}
			n = 10;
		}

		if (unit != null) {
			if (unit.startsWith("min")) n *= 60;
			else if (unit.startsWith("h")) n *= 3600;
		}
		n = Math.min(n, 86400);
		int delta = dir * n;
		media(web, "var t = v.currentTime + (" + delta + "); var max = isFinite(v.duration) ? v.duration : t;" +
				" v.currentTime = Math.max(0, Math.min(max, t));", ((dir > 0) ? "Forward " : "Back ") + words(n));
		return true;
	}

	private static boolean speed(FermataWebView web, String spoken) {
		double s = parseSpeed(spoken.replace(" point ", "."));
		if ((s < 0.25) || (s > 4)) return false;
		setSpeed(web, s);
		return true;
	}

	private static void setSpeed(FermataWebView web, double speed) {
		media(web, "v.playbackRate = " + speed + ";", "Speed " + speed + "x");
	}

	private static double parseSpeed(String s) {
		s = s.trim();
		try {
			return Double.parseDouble(s);
		} catch (NumberFormatException ex) {
			// words
		}
		String[] p = s.split("\\.");
		if (p.length == 2) {
			int a = number(p[0]);
			int b = number(p[1]);
			if ((a >= 0) && (b >= 0)) return Double.parseDouble(a + "." + b);
		}
		return number(s);
	}

	private static int number(String s) {
		if (s == null) return -1;
		s = s.trim().toLowerCase(Locale.ROOT);
		if (s.isEmpty()) return -1;
		try {
			return Integer.parseInt(s);
		} catch (NumberFormatException ex) {
			// words
		}
		return switch (s) {
			case "a", "an", "one" -> 1;
			case "two" -> 2;
			case "three" -> 3;
			case "four" -> 4;
			case "five" -> 5;
			case "six" -> 6;
			case "seven" -> 7;
			case "eight" -> 8;
			case "nine" -> 9;
			case "ten" -> 10;
			case "eleven" -> 11;
			case "twelve" -> 12;
			case "fifteen" -> 15;
			case "twenty" -> 20;
			case "thirty" -> 30;
			case "forty" -> 40;
			case "fifty" -> 50;
			case "sixty" -> 60;
			case "ninety" -> 90;
			default -> -1;
		};
	}

	private static void volume(FermataWebView web, int direction) {
		Context ctx = web.getContext();
		AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
		if (am != null) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI);
	}

	private static void fullScreen(FermataWebView web, boolean youtube) {
		FermataChromeClient c = web.getWebChromeClient();
		if ((c != null) && c.isFullScreen()) return;

		// The same way as the full screen button: the browser tab starts the full screen of its video (or
		// of the page) by itself, see FermataWebView.requestFullScreen()
		if ((c != null) && c.canEnterFullScreen()) c.enterFullScreen();
		else say(web, youtube ? "Start a video first" : "Full screen isn't available");
	}

	private static void open(FermataWebView web, String arg) {
		WebBrowserAddon a = web.getAddon();

		if (a != null) {
			Map<String, String> bookmarks = a.getBookmarks();
			for (Map.Entry<String, String> e : bookmarks.entrySet()) {
				String name = e.getValue();
				if ((name != null) && name.trim().equalsIgnoreCase(arg)) {
					say(web, "Opening " + name);
					web.loadUrl(e.getKey());
					return;
				}
			}
			for (Map.Entry<String, String> e : bookmarks.entrySet()) {
				String name = e.getValue();
				if ((name != null) && !name.isBlank() && name.toLowerCase(Locale.ROOT).contains(arg)) {
					say(web, "Opening " + name);
					web.loadUrl(e.getKey());
					return;
				}
			}
		}

		String d = arg.replace(" dot ", ".").replace(" ", "");
		if (DOMAIN.matcher(d).matches()) {
			say(web, "Opening " + d);
			web.loadUrl("https://" + d);
		} else {
			click(web, arg, true);
		}
	}

	/**
	 * Finds the search field of the page (or a search button / icon that opens it), types the words and
	 * searches. If the page has none, searches Google.
	 */
	private static final String SITE_SEARCH_JS = """
			(function (text, allowOpen) {
			  function vis(el) {
			    if (!el || !el.getClientRects().length) return false;
			    var r = el.getBoundingClientRect();
			    if (r.width < 20 || r.height < 10) return false;
			    if (r.bottom <= 0 || r.top >= innerHeight || r.right <= 0 || r.left >= innerWidth) return false;
			    var cs = getComputedStyle(el);
			    return cs.visibility !== 'hidden' && cs.display !== 'none' && parseFloat(cs.opacity) > 0.1;
			  }
			  function meta(el) {
			    return [el.type, el.name, el.id, (typeof el.className === 'string') ? el.className : '',
			      el.getAttribute('aria-label'), el.getAttribute('placeholder'), el.getAttribute('role'),
			      el.getAttribute('title'), el.getAttribute('data-testid')].join(' ').toLowerCase();
			  }
			  function findInput() {
			    var list = document.querySelectorAll('input,textarea,[contenteditable=true],[role=searchbox]');
			    var best = null, bestScore = 0, bestTop = 0;
			    for (var i = 0; i < list.length; i++) {
			      var el = list[i];
			      if (el.disabled || el.readOnly || !vis(el)) continue;
			      if (el.id && el.id.indexOf('__fermata') === 0) continue;
			      var t = (el.type || '').toLowerCase();
			      if (el.tagName === 'INPUT' && ['text', 'search', 'url', ''].indexOf(t) < 0) continue;
			      var m = meta(el), n = (el.name || '').toLowerCase(), s = 0;
			      if (t === 'search') s += 5;
			      if ((el.getAttribute('role') || '').toLowerCase() === 'searchbox') s += 5;
			      if (m.indexOf('search') >= 0) s += 4;
			      if (['q', 's', 'query', 'keyword', 'keywords', 'k', 'term', 'text'].indexOf(n) >= 0) s += 3;
			      if (el.closest && el.closest('[role=search]')) s += 3;
			      var f = el.form;
			      if (f && ((f.action || '').toLowerCase().indexOf('search') >= 0 ||
			          (f.getAttribute('role') || '') === 'search')) s += 3;
			      if (s === 0) continue;
			      var top = el.getBoundingClientRect().top;
			      if (s > bestScore || (s === bestScore && top < bestTop)) { best = el; bestScore = s; bestTop = top; }
			    }
			    return best;
			  }
			  function findOpener() {
			    var list = document.querySelectorAll('button,[role=button],a,[aria-label],[title],i,span,div');
			    var best = null;
			    for (var i = 0; i < list.length && i < 1500; i++) {
			      var el = list[i];
			      if (el.tagName === 'INPUT' || !vis(el)) continue;
			      var txt = (el.textContent || '').trim();
			      if (txt.length > 24) continue;
			      var m = meta(el) + ' ' + txt.toLowerCase();
			      if (m.indexOf('search') < 0) continue;
			      if (el.tagName === 'DIV' || el.tagName === 'SPAN' || el.tagName === 'I') {
			        if (el.children.length > 2) continue;
			      }
			      var tag = el.tagName;
			      if (tag === 'BUTTON' || tag === 'A' || (el.getAttribute('role') || '') === 'button') return el;
			      if (!best) best = el;
			    }
			    return best;
			  }
			  function setText(el, v) {
			    try { el.focus(); } catch (e) {}
			    if (el.isContentEditable) {
			      document.execCommand('selectAll', false, null);
			      if (!document.execCommand('insertText', false, v)) {
			        el.textContent = v;
			        el.dispatchEvent(new InputEvent('input', {bubbles: true, data: v, inputType: 'insertText'}));
			      }
			      return;
			    }
			    var proto = (el.tagName === 'TEXTAREA') ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
			    var set = Object.getOwnPropertyDescriptor(proto, 'value').set;
			    set.call(el, v);
			    el.dispatchEvent(new InputEvent('input', {bubbles: true, data: v, inputType: 'insertText'}));
			    el.dispatchEvent(new Event('change', {bubbles: true}));
			    try { el.setSelectionRange(v.length, v.length); } catch (e) {}
			  }
			  function key(el, type) {
			    el.dispatchEvent(new KeyboardEvent(type,
			      {key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true, cancelable: true}));
			  }
			  function findButton(el) {
			    var root = el.closest('form') || el.parentElement;
			    for (var d = 0; d < 3 && root; d++, root = root.parentElement) {
			      var bs = root.querySelectorAll('button,[role=button],input[type=submit],input[type=image],a');
			      for (var i = 0; i < bs.length; i++) {
			        var b = bs[i];
			        if (b === el || !vis(b)) continue;
			        var m = meta(b) + ' ' + (b.textContent || '').toLowerCase();
			        if (m.indexOf('search') >= 0 || (b.type || '').toLowerCase() === 'submit') return b;
			      }
			    }
			    return null;
			  }
			  function submit(el) {
			    var f = el.form;
			    if (f) {
			      try { if (f.requestSubmit) f.requestSubmit(); else f.submit(); return; }
			      catch (e) { try { f.submit(); return; } catch (e2) {} }
			    }
			    var b = findButton(el);
			    key(el, 'keydown'); key(el, 'keypress'); key(el, 'keyup');
			    if (b) setTimeout(function () { try { b.click(); } catch (e) {} }, 250);
			  }

			  var inp = findInput();
			  if (inp) {
			    setText(inp, text);
			    setTimeout(function () { submit(inp); }, 250);
			    return 'typed';
			  }
			  if (allowOpen) {
			    var o = findOpener();
			    if (o) { try { o.click(); } catch (e) {} return 'opened'; }
			  }
			  return 'none';
			})(__TEXT__, __OPEN__);
			""";

	/** "Search ...": types the words in the search bar of the site (opening it if needed), or else searches Google. */
	private static void siteSearch(FermataWebView web, String q, boolean allowOpen) {
		web.markTrustedTap(); // the search may take the page to another address
		web.evaluateJavascript(SITE_SEARCH_JS.replace("__TEXT__", JSONObject.quote(q))
				.replace("__OPEN__", String.valueOf(allowOpen)), r -> {
			String res = jsString(r);

			if ("typed".equals(res)) {
				say(web, "Searching for " + q, 2500);
			} else if ("opened".equals(res)) {
				web.postDelayed(() -> siteSearch(web, q, false), 900); // let the search bar open
			} else {
				say(web, "No search bar here, searching Google for " + q, 3000);
				web.loadUrl(SEARCH_URL + Uri.encode(q));
			}
		});
	}

	/** Taps the link or button that best matches the words; if there's none, optionally searches for them. */
	private static void click(FermataWebView web, String words, boolean searchIfNone) {
		// The page is told to go to another site by a script, not by a tap: don't mistake it for a pop-up
		web.markTrustedTap();
		web.evaluateJavascript(CLICK_JS.replace("__SPOKEN__", JSONObject.quote(words)), r -> {
			if ((r != null) && r.contains("true")) {
				say(web, "Tapped: " + words, 2000);
			} else if (searchIfNone) {
				say(web, "Searching for " + words);
				web.loadUrl(SEARCH_URL + Uri.encode(words));
			} else {
				say(web, "Couldn't find \"" + words + "\"");
			}
		});
	}

	// ---------------------------------------------------------------------------------------------
	// Spoken feedback and reading aloud
	// ---------------------------------------------------------------------------------------------

	/**
	 * Says the text, if the spoken feedback is turned on. While the voice control that goes on
	 * listening is up, nothing is said out: the microphone would hear the speech and take it for a
	 * command.
	 */
	public static void speak(FermataWebView web, String text) {
		MainActivityDelegate app = MainActivityDelegate.get(web.getContext());
		if (app != null) {
			if (app.isVoiceControlActive()) return;
			// The AI assistant's microphone would hear it too, and take it for what was said
			var ai = me.aap.fermata.ai.AssistantManager.get(app);
			if ((ai != null) && ai.isTalking()) return;
		}
		WebBrowserAddon a = web.getAddon();
		if ((a != null) && a.isVoiceFeedback()) WebSpeech.speak(web.getContext(), text);
	}

	/**
	 * Reads the text out, whatever the spoken feedback setting is: the person asked for it. The
	 * microphone of the voice control that goes on listening would hear the reading and take it for
	 * commands, so the listening ends before the reading starts.
	 */
	private static void readAloud(FermataWebView web, String text) {
		MainActivityDelegate a = MainActivityDelegate.get(web.getContext());
		if ((a != null) && a.isVoiceControlActive()) a.stopVoiceControl();
		WebSpeech.speak(web.getContext(), text);
	}

	/** The value that evaluateJavascript() gives for a string result, or null. */
	private static String jsString(String r) {
		if ((r == null) || "null".equals(r)) return null;
		try {
			Object o = new JSONTokener(r).nextValue();
			return (o instanceof String) ? (String) o : null;
		} catch (JSONException ex) {
			return null;
		}
	}

	private static final String READ_TITLE_JS = """
			(function () {
			  var m = document.querySelector('meta[property="og:title"]');
			  var t = (m && m.content) || document.title || '';
			  return t.replace(/\\s*[-|]\\s*YouTube$/, '').trim();
			})()""";

	private static final String READ_PAGE_JS = """
			(function () {
			  var best = null, bl = 0, c = document.querySelectorAll('article, main, [role="main"]');
			  for (var i = 0; i < c.length; i++) {
			    var l = (c[i].textContent || '').length;
			    if (l > bl) { bl = l; best = c[i]; }
			  }
			  var root = (best && bl > 400) ? best : document.body;
			  if (!root) return '';
			  var copy = root.cloneNode(true);
			  var junk = copy.querySelectorAll('script,style,noscript,nav,header,footer,aside,form,button,iframe,svg,' +
			    '[role="navigation"],[aria-hidden="true"]');
			  for (var j = 0; j < junk.length; j++) junk[j].remove();
			  var text = (copy.textContent || '').replace(/\\s+/g, ' ').trim();
			  var m = document.querySelector('meta[property="og:title"]');
			  var title = ((m && m.content) || document.title || '').trim();
			  return JSON.stringify({title: title, text: text.substring(0, 8000)});
			})()""";

	private static final String HEADLINES_JS = """
			(function (youtube) {
			  var out = [], seen = Object.create(null);
			  function add(t) {
			    t = String(t || '').replace(/\\s+/g, ' ').trim();
			    if (t.length < 4 || t.length > 160) return;
			    var k = t.toLowerCase();
			    if (seen[k]) return;
			    seen[k] = 1;
			    out.push(t);
			  }
			  function visible(e) {
			    return e.getClientRects().length > 0 && e.getBoundingClientRect().bottom > 0;
			  }
			  var h = document.querySelectorAll('h1,h2,h3,[role="heading"]');
			  for (var i = 0; i < h.length && out.length < 10; i++) {
			    if (visible(h[i])) add(h[i].textContent);
			  }
			  if (youtube && out.length < 3) {
			    out = [];
			    seen = Object.create(null);
			    var a = document.querySelectorAll('a[href*="/watch?"]');
			    for (var j = 0; j < a.length && out.length < 8; j++) {
			      if (!visible(a[j])) continue;
			      var l = a[j].getAttribute('aria-label') || a[j].getAttribute('title') || '';
			      add(l.split(/ - \\d+ (?:seconds?|minutes?|hours?)/)[0]);
			    }
			  }
			  return JSON.stringify(out.slice(0, 10));
			})(__YOUTUBE__)""";

	private static void readTitle(FermataWebView web) {
		web.evaluateJavascript(READ_TITLE_JS, r -> {
			String t = jsString(r);
			if ((t == null) || t.isBlank()) say(web, "There's no title");
			else {
				show(web, t, 6000);
				readAloud(web, t);
			}
		});
	}

	private static void readPage(FermataWebView web) {
		web.evaluateJavascript(READ_PAGE_JS, r -> {
			String s = jsString(r);
			if (s == null) {
				say(web, "There's nothing to read");
				return;
			}

			try {
				JSONObject o = new JSONObject(s);
				String title = o.optString("title");
				String text = o.optString("text");
				if (text.length() < 40) {
					say(web, "There's nothing to read on this page");
					return;
				}
				show(web, "Reading... say \"stop reading\" to cancel", 5000);
				readAloud(web, (title.isEmpty() ? "" : title + ". ") + text);
			} catch (JSONException ex) {
				Log.e(ex, "Failed to read the page");
				say(web, "Couldn't read this page");
			}
		});
	}

	/**
	 * Reads the results of the page with their numbers, and shows the numbers on the page, so that they can be
	 * opened with "open result 3". Pages without links to number are read the old way, by their headings.
	 */
	private static void readHeadlines(FermataWebView web, boolean youtube) {
		web.evaluateJavascript(NUM_JS + "window.__fermataNum.read();", r -> {
			String s = jsString(r);

			try {
				JSONArray a = (s == null) ? null : new JSONArray(s);
				if ((a == null) || (a.length() == 0)) {
					readHeadlinesPlain(web, youtube);
					return;
				}

				StringBuilder sb = new StringBuilder();
				for (int i = 0; i < a.length(); i++) {
					sb.append(i + 1).append(": ").append(a.optString(i)).append(". ");
				}
				sb.append("Say open result and a number.");
				show(web, "Reading " + a.length() + " results", 4000);
				readAloud(web, sb.toString());
			} catch (JSONException ex) {
				Log.e(ex, "Failed to read the results");
				readHeadlinesPlain(web, youtube);
			}
		});
	}

	private static void readHeadlinesPlain(FermataWebView web, boolean youtube) {
		web.evaluateJavascript(HEADLINES_JS.replace("__YOUTUBE__", String.valueOf(youtube)), r -> {
			String s = jsString(r);

			try {
				JSONArray a = (s == null) ? null : new JSONArray(s);
				if ((a == null) || (a.length() == 0)) {
					say(web, "I couldn't find any headlines");
					return;
				}

				StringBuilder sb = new StringBuilder();
				for (int i = 0; i < a.length(); i++) {
					sb.append(i + 1).append(": ").append(a.optString(i)).append(". ");
				}
				show(web, "Reading " + a.length() + " headlines", 4000);
				readAloud(web, sb.toString());
			} catch (JSONException ex) {
				Log.e(ex, "Failed to read the headlines");
				say(web, "Couldn't read the headlines");
			}
		});
	}

	// ---------------------------------------------------------------------------------------------
	// Bookmarks and history
	// ---------------------------------------------------------------------------------------------

	private static String pageName(FermataWebView web) {
		String t = web.getTitle();
		if (t != null) t = t.replaceAll("\\s*[-|]\\s*YouTube$", "").trim();

		if ((t == null) || t.isEmpty()) {
			String u = web.getUrl();
			t = (u == null) ? null : Uri.parse(u).getHost();
		}

		return (t == null) ? "" : t;
	}

	private static String findBookmark(Map<String, String> bookmarks, String arg) {
		String q = arg.toLowerCase(Locale.ROOT);

		for (Map.Entry<String, String> e : bookmarks.entrySet()) {
			String name = e.getValue();
			if ((name != null) && name.trim().equalsIgnoreCase(arg)) return e.getKey();
		}
		for (Map.Entry<String, String> e : bookmarks.entrySet()) {
			String name = e.getValue();
			if ((name != null) && !name.isBlank() && name.toLowerCase(Locale.ROOT).contains(q)) return e.getKey();
		}
		return null;
	}

	private static void addBookmark(FermataWebView web, String name) {
		WebBrowserAddon a = web.getAddon();
		String url = web.getUrl();

		if ((a == null) || (url == null) || url.isEmpty()) {
			say(web, "There's nothing to bookmark");
			return;
		}

		String existing = a.getBookmarks().get(url);
		if (existing != null) {
			say(web, "Already bookmarked as " + existing);
			return;
		}

		String n = ((name == null) || name.isBlank()) ? pageName(web) : name.trim();
		if (n.isEmpty()) n = url;
		a.addBookmark(n, url);
		say(web, "Bookmarked " + n);
	}

	private static void removeBookmark(FermataWebView web, String name) {
		WebBrowserAddon a = web.getAddon();
		if (a == null) return;

		Map<String, String> bookmarks = a.getBookmarks();
		boolean current = (name == null) || name.isBlank();
		String url = null;

		if (current) {
			String cur = web.getUrl();
			if ((cur != null) && bookmarks.containsKey(cur)) url = cur;
		} else {
			url = findBookmark(bookmarks, name.trim());
		}

		if (url == null) {
			say(web, current ? "This page isn't bookmarked" : "I couldn't find a bookmark called " + name.trim());
			return;
		}

		String removed = bookmarks.get(url);
		a.removeBookmark(url);
		say(web, "Removed the bookmark " + removed);
	}

	private static void openBookmark(FermataWebView web, String name) {
		WebBrowserAddon a = web.getAddon();
		Map<String, String> bookmarks = (a == null) ? Collections.emptyMap() : a.getBookmarks();
		String url = findBookmark(bookmarks, name);

		if (url == null) {
			say(web, "I couldn't find a bookmark called " + name);
			return;
		}

		say(web, "Opening " + bookmarks.get(url), 2500);
		web.loadUrl(url);
	}

	private static void listBookmarks(FermataWebView web) {
		WebBrowserAddon a = web.getAddon();
		Map<String, String> bookmarks = (a == null) ? Collections.emptyMap() : a.getBookmarks();
		List<String> names = new ArrayList<>();

		for (String n : bookmarks.values()) {
			if ((n != null) && !n.isBlank()) names.add(n.trim());
		}

		if (names.isEmpty()) {
			say(web, "You have no bookmarks. Say bookmark this page to add one.");
			return;
		}

		int max = 8;
		String shown = String.join(", ", names.subList(0, Math.min(max, names.size())));
		String more = (names.size() > max) ? ", and " + (names.size() - max) + " more" : "";
		say(web, "Bookmarks: " + shown + more + ". Say open bookmark, then a name.", 10000);
	}

	private static String historyTitle(WebHistoryItem item) {
		if (item == null) return "";
		String t = item.getTitle();

		if ((t == null) || t.isBlank()) {
			String u = item.getUrl();
			t = (u == null) ? null : Uri.parse(u).getHost();
		}

		return (t == null) ? "" : t.trim();
	}

	private static void listHistory(FermataWebView web) {
		WebBackForwardList h = web.copyBackForwardList();
		List<String> titles = new ArrayList<>();

		for (int i = h.getCurrentIndex() - 1; (i >= 0) && (titles.size() < 5); i--) {
			String t = historyTitle(h.getItemAtIndex(i));
			if (!t.isEmpty()) titles.add(t);
		}

		if (titles.isEmpty()) {
			say(web, "There are no earlier pages");
			return;
		}

		StringBuilder sb = new StringBuilder("Recent pages: ");
		for (int i = 0; i < titles.size(); i++) {
			sb.append(i + 1).append(": ").append(titles.get(i)).append(". ");
		}
		sb.append("Say go back to, then a name.");
		say(web, sb.toString(), 10000);
	}

	private static void goToHistory(FermataWebView web, String arg) {
		WebBackForwardList h = web.copyBackForwardList();
		int cur = h.getCurrentIndex();
		String[] words = arg.toLowerCase(Locale.ROOT).split(" ");

		for (int i = cur - 1; i >= 0; i--) {
			WebHistoryItem item = h.getItemAtIndex(i);
			if (item == null) continue;

			String url = item.getUrl();
			String hay = (historyTitle(item) + " " + ((url == null) ? "" : url)).toLowerCase(Locale.ROOT);
			boolean all = true;

			for (String w : words) {
				if (!w.isEmpty() && !hay.contains(w)) {
					all = false;
					break;
				}
			}

			if (all) {
				say(web, "Going back to " + historyTitle(item), 2500);
				web.goBackOrForward(i - cur);
				return;
			}
		}

		say(web, "I couldn't find " + arg + " in your history");
	}

	/**
	 * The extra commands. Called with run = false it only tells whether the text is one of them (to split
	 * "a and b" and to know what is a command), with run = true it also does it.
	 */
	private static boolean extra(FermataWebView web, String t, boolean youtube, boolean run) {
		Matcher m;

		// Numbered links and results
		if (SHOW_NUMBERS.matcher(t).matches()) {
			if (run) showNumbers(web);
			return true;
		}
		if (HIDE_NUMBERS.matcher(t).matches()) {
			if (run) hideNumbers(web);
			return true;
		}
		if (NEXT_RESULT.matcher(t).matches()) {
			if (run) stepResult(web, 1);
			return true;
		}
		if (PREV_RESULT.matcher(t).matches()) {
			if (run) stepResult(web, -1);
			return true;
		}
		if (OPEN_IT.matcher(t).matches()) {
			if (run) openSelected(web);
			return true;
		}
		if (!youtube && NEXT_VIDEO.matcher(t).matches()) {
			if (run) videoButton(web, true);
			return true;
		}
		if (!youtube && PREV_VIDEO.matcher(t).matches()) {
			if (run) videoButton(web, false);
			return true;
		}

		int n = pickIndex(t);
		if (n >= 0) {
			if (run) pick(web, n);
			return true;
		}

		// Time
		if (RESTART.matcher(t).matches()) {
			if (run) media(web, "v.currentTime = 0; var p = v.play(); if (p && p.catch) p.catch(function () {});",
					"Restarted");
			return true;
		}
		if ((m = GOTO_TIME.matcher(t)).matches()) {
			int secs = parseTime(m.group(1));
			if (secs >= 0) {
				if (run) seekTo(web, secs);
				return true;
			}
		}
		if (LOOP_ON.matcher(t).matches()) {
			if (run) media(web, "v.loop = true;", "Loop on");
			return true;
		}
		if (LOOP_OFF.matcher(t).matches()) {
			if (run) media(web, "v.loop = false;", "Loop off");
			return true;
		}
		if (SLEEP_CANCEL.matcher(t).matches()) {
			if (run) cancelSleep(web, true);
			return true;
		}
		if (((m = SLEEP_AFTER.matcher(t)).matches() || (m = SLEEP_TIMER.matcher(t)).matches())) {
			int secs = parseDuration(m.group(1));
			if (secs > 0) {
				if (run) setSleep(web, secs);
				return true;
			}
		}

		// YouTube and video players
		if (SKIP_AD.matcher(t).matches()) {
			if (run) skipAd(web);
			return true;
		}
		if ((m = CAPTIONS.matcher(t)).matches()) {
			if (run) {
				String s = (m.group(1) != null) ? m.group(1) : (m.group(2) != null) ? m.group(2) : m.group(3);
				captions(web, !((s != null) && (s.equals("off") || s.equals("disable") || s.equals("hide"))));
			}
			return true;
		}
		if ((m = QUALITY.matcher(t)).matches()) {
			int q = parseQuality(m.group(1));
			if (q >= 0) {
				if (run) quality(web, q);
				return true;
			}
		}
		if (LIKE.matcher(t).matches()) {
			if (run) like(web, true);
			return true;
		}
		if (UNLIKE.matcher(t).matches()) {
			if (run) like(web, false);
			return true;
		}
		if (WATCH_LATER.matcher(t).matches()) {
			if (run) watchLater(web);
			return true;
		}
		// Browsing
		if ((m = SCROLL_EDGE.matcher(t)).matches()) {
			if (run) {
				String s = (m.group(1) != null) ? m.group(1) : (m.group(2) != null) ? m.group(2) : m.group(3);
				web.evaluateJavascript("window.scrollTo(0, " + ("top".equals(s) ? "0" :
						"Math.max(document.documentElement.scrollHeight, document.body ? document.body.scrollHeight : 0)") +
						");", null);
			}
			return true;
		}
		if (!youtube && GO_HOME.matcher(t).matches()) {
			if (run) goHome(web);
			return true;
		}
		if (STOP_LOADING.matcher(t).matches()) {
			if (run) {
				web.stopLoading();
				say(web, "Stopped loading", 2000);
			}
			return true;
		}
		if ((m = ZOOM.matcher(t)).matches()) {
			if (run) {
				String s = (m.group(1) != null) ? m.group(1) : m.group(2);
				zoom(web, (s == null) ? 0 : (s.equals("in") || s.equals("bigger") || s.equals("larger")) ? 1 : -1);
			}
			return true;
		}
		if ((m = DESKTOP.matcher(t)).matches()) {
			if (run) {
				String s = (m.group(1) != null) ? m.group(1) : m.group(2);
				boolean off = "off".equals(s) || t.startsWith("disable") || t.startsWith("stop using");
				desktop(web, (s == null && !off) ? null : !off);
			}
			return true;
		}
		if (MOBILE_MODE.matcher(t).matches()) {
			if (run) desktop(web, false);
			return true;
		}
		if (FIND_NEXT.matcher(t).matches()) {
			if (run) findStep(web, true);
			return true;
		}
		if (FIND_PREV.matcher(t).matches()) {
			if (run) findStep(web, false);
			return true;
		}
		if (FIND_CLEAR.matcher(t).matches()) {
			if (run) findClear(web);
			return true;
		}
		if ((m = FIND.matcher(t)).matches()) {
			if (run) find(web, m.group(1).trim());
			return true;
		}
		if (NEXT_PAGE.matcher(t).matches()) {
			if (run) nextPage(web);
			return true;
		}
		if (LOAD_MORE.matcher(t).matches()) {
			if (run) loadMore(web);
			return true;
		}

		return false;
	}

	// ---------------------------------------------------------------------------------------------
	// Numbers: "open result 3", "next result", "open it"
	// ---------------------------------------------------------------------------------------------

	/**
	 * Numbers the links of the page: the results of a search, the headlines of a news site, the videos
	 * of YouTube. Badges with the numbers are drawn over them, so that the person can see what to say.
	 * Defines window.__fermataNum once; safe to run again.
	 */
	private static final String NUM_JS = """
			(function () {
			  if (window.__fermataNum) return;
			  var S = window.__fermataNum = {items: [], cur: -1, href: '', on: false, badges: [], timer: null, hl: null};
			  var MAX = 30;
			  function clean(t) { return String(t || '').replace(/\\s+/g, ' ').trim(); }
			  function vis(el) {
			    if (!el || !el.getClientRects().length) return false;
			    var r = el.getBoundingClientRect();
			    if (r.width < 8 || r.height < 8) return false;
			    var cs = getComputedStyle(el);
			    return cs.visibility !== 'hidden' && cs.display !== 'none' && parseFloat(cs.opacity) > 0.1;
			  }
			  function inChrome(el) {
			    return !!(el.closest && el.closest(
			      'nav,header,footer,aside,[role=navigation],[role=banner],[role=contentinfo],[id^=__fermata]'));
			  }
			  function ytId(h) {
			    var m = /[?&]v=([\\w-]{6,})/.exec(h) || /\\/shorts\\/([\\w-]{6,})/.exec(h);
			    return m ? m[1] : null;
			  }
			  function ytTitle(a) {
			    var l = a.getAttribute('aria-label') || a.getAttribute('title') || '';
			    l = l.split(/ - \\d+ (?:seconds?|minutes?|hours?)/)[0];
			    if (clean(l).length < 4) {
			      var h = a.closest('ytm-video-with-context-renderer,ytm-compact-video-renderer,ytm-rich-item-renderer,' +
			        'ytm-shorts-lockup-view-model,ytm-media-item,yt-lockup-view-model');
			      var t = h && h.querySelector('h3,h4,.media-item-headline,.compact-media-item-headline,[class*=title]');
			      l = t ? t.textContent : (a.textContent || '');
			    }
			    return clean(l);
			  }
			  function collect() {
			    var out = [], seen = Object.create(null);
			    function add(el, text, key) {
			      text = clean(text);
			      if (text.length < 3 || seen[key]) return;
			      seen[key] = 1;
			      out.push({el: el, text: text.substring(0, 140)});
			    }
			    var as = document.querySelectorAll('a[href]'), i;
			    if (/(^|\\.)youtube\\.com$/.test(location.hostname)) {
			      for (i = 0; i < as.length && out.length < MAX; i++) {
			        var id = ytId(as[i].href || '');
			        if (!id || !vis(as[i]) || as[i].closest('.html5-video-player,#player,ytm-player')) continue;
			        add(as[i], ytTitle(as[i]), id);
			      }
			      return out;
			    }
			    var cand = [], nh = 0, here = location.href.split('#')[0];
			    for (i = 0; i < as.length; i++) {
			      var a = as[i], h = a.href || '';
			      if (!/^https?:/i.test(h) || h.split('#')[0] === here || !vis(a) || inChrome(a)) continue;
			      var img = a.querySelector('img');
			      var t = clean(a.getAttribute('aria-label') || a.textContent || (img && img.alt) || '');
			      var hd = a.querySelector('h1,h2,h3,h4,h5,[role=heading]') ||
			        (a.closest && a.closest('h1,h2,h3,h4,h5,[role=heading]'));
			      if (hd) {
			        t = clean(hd.textContent) || t;
			        nh++;
			      } else if (t.length < 25) {
			        continue;
			      }
			      cand.push({a: a, t: t, h: h.split('#')[0], hd: !!hd});
			    }
			    for (i = 0; i < cand.length && out.length < MAX; i++) {
			      if (nh >= 3 && !cand[i].hd) continue;
			      add(cand[i].a, cand[i].t, cand[i].h);
			    }
			    return out;
			  }
			  function clearBadges() {
			    for (var i = 0; i < S.badges.length; i++) {
			      if (S.badges[i].parentNode) S.badges[i].parentNode.removeChild(S.badges[i]);
			    }
			    S.badges = [];
			    if (S.timer) { clearInterval(S.timer); S.timer = null; }
			  }
			  function place() {
			    for (var i = 0; i < S.badges.length; i++) {
			      var b = S.badges[i], el = S.items[i] && S.items[i].el;
			      if (!el || !el.isConnected) { b.style.display = 'none'; continue; }
			      var r = el.getBoundingClientRect();
			      b.style.display = 'block';
			      b.style.left = Math.max(0, r.left + window.scrollX) + 'px';
			      b.style.top = Math.max(0, r.top + window.scrollY) + 'px';
			    }
			  }
			  function showBadges() {
			    clearBadges();
			    if (!document.body) return;
			    for (var i = 0; i < S.items.length; i++) {
			      var b = document.createElement('div');
			      b.id = '__fermataNumBadge' + i;
			      b.textContent = String(i + 1);
			      b.style.cssText = 'position:absolute;z-index:2147483645;min-width:30px;height:30px;line-height:26px;' +
			        'padding:0 6px;box-sizing:border-box;text-align:center;border-radius:15px;background:#ffd600;' +
			        'color:#000;font:bold 18px sans-serif;border:2px solid #000;pointer-events:none;';
			      document.body.appendChild(b);
			      S.badges.push(b);
			    }
			    place();
			    S.timer = setInterval(place, 700);
			  }
			  function fresh(force) {
			    var ok = !force && S.items.length > 0 && S.href === location.href;
			    for (var i = 0; ok && i < S.items.length; i++) if (!S.items[i].el.isConnected) ok = false;
			    if (!ok) {
			      S.items = collect();
			      S.href = location.href;
			      S.cur = -1;
			      if (S.on) showBadges();
			    }
			    return S.items.length;
			  }
			  function mark(i) {
			    if (S.hl) { try { S.hl.style.outline = S.hlOld || ''; } catch (e) {} }
			    S.cur = i;
			    var el = S.items[i].el;
			    S.hl = el;
			    S.hlOld = el.style.outline;
			    el.style.outline = '4px solid #ffd600';
			    try { el.scrollIntoView({block: 'center'}); } catch (e) {}
			  }
			  function on() { if (!S.on) { S.on = true; showBadges(); } }
			  S.show = function () {
			    S.on = true;
			    fresh(true);
			    showBadges();
			    return JSON.stringify({count: S.items.length});
			  };
			  S.hide = function () {
			    S.on = false;
			    clearBadges();
			    if (S.hl) { try { S.hl.style.outline = S.hlOld || ''; } catch (e) {} S.hl = null; }
			    return JSON.stringify({count: 0});
			  };
			  S.read = function () {
			    S.on = true;
			    fresh(true);
			    showBadges();
			    var t = [];
			    for (var i = 0; i < S.items.length && i < 10; i++) t.push(S.items[i].text);
			    return JSON.stringify(t);
			  };
			  S.pick = function (n) {
			    var len = fresh(false);
			    if (!len) return JSON.stringify({ok: false, count: 0});
			    var i = (n === 0) ? len - 1 : n - 1;
			    if (i < 0 || i >= len) return JSON.stringify({ok: false, count: len});
			    on();
			    mark(i);
			    S.items[i].el.click();
			    return JSON.stringify({ok: true, n: i + 1, text: S.items[i].text, count: len});
			  };
			  S.step = function (dir) {
			    var len = fresh(false);
			    if (!len) return JSON.stringify({ok: false, count: 0});
			    var i = (S.cur < 0) ? ((dir > 0) ? 0 : len - 1) : S.cur + dir;
			    if (i < 0 || i >= len) return JSON.stringify({ok: false, count: len, edge: true});
			    on();
			    mark(i);
			    return JSON.stringify({ok: true, n: i + 1, text: S.items[i].text, count: len});
			  };
			  S.openCur = function () {
			    if (S.cur < 0 || !S.items[S.cur] || !S.items[S.cur].el.isConnected) return JSON.stringify({ok: false});
			    var it = S.items[S.cur];
			    it.el.click();
			    return JSON.stringify({ok: true, n: S.cur + 1, text: it.text});
			  };
			})();
			""";

	private static void numCall(FermataWebView web, String call, boolean tap, Consumer<JSONObject> done) {
		if (tap) web.markTrustedTap(); // opening a link may take the page to another address
		web.evaluateJavascript(NUM_JS + "window.__fermataNum." + call + ";", r -> {
			String s = jsString(r);
			if (s == null) {
				say(web, "I couldn't number this page");
				return;
			}
			try {
				done.accept(new JSONObject(s));
			} catch (JSONException ex) {
				Log.e(ex, "Failed to read the numbered links");
				say(web, "I couldn't number this page");
			}
		});
	}

	private static void showNumbers(FermataWebView web) {
		numCall(web, "show()", false, o -> {
			int c = o.optInt("count");
			if (c == 0) say(web, "I couldn't find any results to number");
			else say(web, c + " results numbered. Say open result and a number.", 5000);
		});
	}

	private static void hideNumbers(FermataWebView web) {
		numCall(web, "hide()", false, o -> show(web, "Numbers hidden", 2000));
	}

	private static void pick(FermataWebView web, int n) {
		numCall(web, "pick(" + n + ")", true, o -> {
			if (o.optBoolean("ok")) {
				say(web, "Opening " + o.optInt("n") + ": " + o.optString("text"), 4000);
			} else if (o.optInt("count") == 0) {
				say(web, "I couldn't find any results on this page");
			} else {
				say(web, "There are only " + o.optInt("count") + " results");
			}
		});
	}

	private static void stepResult(FermataWebView web, int dir) {
		numCall(web, "step(" + dir + ")", false, o -> {
			if (o.optBoolean("ok")) {
				say(web, "Result " + o.optInt("n") + ": " + o.optString("text") + ". Say open it.", 6000);
			} else if (o.optInt("count") == 0) {
				say(web, "I couldn't find any results on this page");
			} else {
				say(web, (dir > 0) ? "That's the last result" : "That's the first result");
			}
		});
	}

	private static void openSelected(FermataWebView web) {
		numCall(web, "openCur()", true, o -> {
			if (o.optBoolean("ok")) say(web, "Opening " + o.optInt("n") + ": " + o.optString("text"), 4000);
			else say(web, "Nothing is selected. Say next result first, or open result and a number.");
		});
	}

	/** The result number that the text asks for (0 = the last one), or -1. */
	private static int pickIndex(String t) {
		Matcher m;
		if ((m = PICK1.matcher(t)).matches() || (m = PICK2.matcher(t)).matches() ||
				(m = PICK3.matcher(t)).matches()) {
			return parseIndex(m.group(1));
		}
		return -1;
	}

	private static int parseIndex(String s) {
		s = s.trim().toLowerCase(Locale.ROOT).replace('-', ' ');
		if (s.equals("last")) return 0;
		Matcher m = Pattern.compile("^(\\d{1,2})(?:st|nd|rd|th)?$").matcher(s);
		if (m.matches()) {
			int n = Integer.parseInt(m.group(1));
			return ((n >= 1) && (n <= 30)) ? n : -1;
		}
		switch (s) {
			case "first": return 1;
			case "second": return 2;
			case "third": return 3;
			case "fourth": return 4;
			case "fifth": return 5;
			case "sixth": return 6;
			case "seventh": return 7;
			case "eighth": return 8;
			case "ninth": return 9;
			case "tenth": return 10;
			case "eleventh": return 11;
			case "twelfth": return 12;
			case "thirteenth": return 13;
			case "fourteenth": return 14;
			case "fifteenth": return 15;
			case "sixteenth": return 16;
			case "seventeenth": return 17;
			case "eighteenth": return 18;
			case "nineteenth": return 19;
			case "twentieth": return 20;
			default: break;
		}
		if (s.equals("a") || s.equals("an")) return -1;
		double d = wordNumber(s);
		return ((d >= 1) && (d <= 30) && (d == Math.floor(d))) ? (int) d : -1;
	}

	// ---------------------------------------------------------------------------------------------
	// Numbers and times in words
	// ---------------------------------------------------------------------------------------------

	private static final String[] SMALL = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight",
			"nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen",
			"eighteen", "nineteen"};
	private static final String[] TENS = {"", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy",
			"eighty", "ninety"};

	private static int smallNumber(String w) {
		for (int i = 0; i < SMALL.length; i++) if (SMALL[i].equals(w)) return i;
		for (int i = 2; i < TENS.length; i++) if (TENS[i].equals(w)) return i * 10;
		return -1;
	}

	/** A number in digits or words ("5", "twenty five", "half an", "a"), or -1. */
	private static double wordNumber(String s) {
		s = s.trim().toLowerCase(Locale.ROOT).replace('-', ' ');
		if (s.isEmpty()) return -1;
		try {
			double d = Double.parseDouble(s);
			return (d >= 0) ? d : -1;
		} catch (NumberFormatException ex) {
			// words
		}
		if (s.equals("half") || s.equals("half a") || s.equals("half an")) return 0.5;
		if (s.equals("a") || s.equals("an")) return 1;
		String[] p = s.split(" ");
		if (p.length == 1) return smallNumber(p[0]);
		if (p.length == 2) {
			int a = smallNumber(p[0]);
			int b = smallNumber(p[1]);
			return ((a >= 20) && (a % 10 == 0) && (b >= 1) && (b <= 9)) ? (a + b) : -1;
		}
		return -1;
	}

	private static final Pattern DUR_PART = Pattern.compile(
			"(\\d+(?:\\.\\d+)?|[a-z]+(?:[- ][a-z]+)?) ?(hours?|hrs?|minutes?|mins?|seconds?|secs?)");

	/** "5 minutes", "an hour", "half an hour", "1 minute 30 seconds": the seconds, or -1. */
	private static int parseDuration(String s) {
		s = s.trim().replaceAll("\\band\\b", " ").replaceAll("\\s+", " ").trim();
		if (s.isEmpty()) return -1;
		Matcher m = DUR_PART.matcher(s);
		double total = 0;
		int end = 0;
		boolean any = false;

		while (m.find()) {
			if (!s.substring(end, m.start()).trim().isEmpty()) return -1;
			double n = wordNumber(m.group(1));
			if (n < 0) return -1;
			String u = m.group(2);
			total += n * (u.startsWith("h") ? 3600 : u.startsWith("m") ? 60 : 1);
			end = m.end();
			any = true;
		}

		if (!any || !s.substring(end).trim().isEmpty()) return -1;
		return (int) Math.round(total);
	}

	private static final Pattern CLOCK = Pattern.compile("^(\\d{1,2}):(\\d{2})(?::(\\d{2}))?$");
	private static final Pattern MIN_SEC = Pattern.compile("^(\\d{1,2}) (\\d{2})$");

	/** A position in the video: "1:30", "1 30", "5 minutes", "1 minute 30 seconds". The seconds, or -1. */
	private static int parseTime(String s) {
		s = s.trim().replaceAll(" mark$", "").trim();
		Matcher m = CLOCK.matcher(s);
		if (m.matches()) {
			int a = Integer.parseInt(m.group(1));
			int b = Integer.parseInt(m.group(2));
			if (b >= 60) return -1;
			if (m.group(3) == null) return a * 60 + b;
			int c = Integer.parseInt(m.group(3));
			return (c >= 60) ? -1 : (a * 3600 + b * 60 + c);
		}
		if ((m = MIN_SEC.matcher(s)).matches()) {
			int b = Integer.parseInt(m.group(2));
			return (b >= 60) ? -1 : (Integer.parseInt(m.group(1)) * 60 + b);
		}
		return parseDuration(s);
	}

	private static String clock(int secs) {
		int h = secs / 3600;
		int mi = (secs % 3600) / 60;
		int se = secs % 60;
		return (h > 0) ? String.format(Locale.ROOT, "%d:%02d:%02d", h, mi, se) :
				String.format(Locale.ROOT, "%d:%02d", mi, se);
	}

	private static String words(int secs) {
		int h = secs / 3600;
		int mi = (secs % 3600) / 60;
		int se = secs % 60;
		List<String> p = new ArrayList<>();
		if (h > 0) p.add(h + ((h == 1) ? " hour" : " hours"));
		if (mi > 0) p.add(mi + ((mi == 1) ? " minute" : " minutes"));
		if ((se > 0) || p.isEmpty()) p.add(se + ((se == 1) ? " second" : " seconds"));
		return String.join(" ", p);
	}

	private static void seekTo(FermataWebView web, int secs) {
		media(web, "var max = isFinite(v.duration) ? v.duration : " + secs + ";" +
				" v.currentTime = Math.max(0, Math.min(max, " + secs + "));", "Jumped to " + clock(secs));
	}

	// ---------------------------------------------------------------------------------------------
	// Sleep timer
	// ---------------------------------------------------------------------------------------------

	private static final android.os.Handler TIMER_HANDLER = new android.os.Handler(android.os.Looper.getMainLooper());
	private static Runnable sleepTask;

	private static void setSleep(FermataWebView web, int secs) {
		cancelSleep(web, false);
		sleepTask = () -> {
			sleepTask = null;
			try {
				media(web, "v.pause();", null);
				MainActivityDelegate.get(web.getContext()).getMediaSessionCallback().onPause();
				say(web, "Sleep timer finished");
			} catch (Exception ex) {
				Log.e(ex, "Sleep timer failed");
			}
		};
		TIMER_HANDLER.postDelayed(sleepTask, secs * 1000L);
		say(web, "Stopping in " + words(secs), 3000);
	}

	private static void cancelSleep(FermataWebView web, boolean tell) {
		boolean was = sleepTask != null;
		if (was) {
			TIMER_HANDLER.removeCallbacks(sleepTask);
			sleepTask = null;
		}
		if (tell) say(web, was ? "Sleep timer cancelled" : "There's no sleep timer");
	}

	// ---------------------------------------------------------------------------------------------
	// YouTube and video players
	// ---------------------------------------------------------------------------------------------

	private static final String SKIP_AD_JS = """
			(function () {
			  var sel = '.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button,' +
			    '.ytp-ad-skip-button-container button,.ytp-ad-skip-button-slot button,button[class*="skip-button"],' +
			    '.videoAdUiSkipButton,.ytm-skip-ad-button button,[class*="skip-ad"] button';
			  var l = document.querySelectorAll(sel);
			  for (var i = 0; i < l.length; i++) {
			    if (l[i].getClientRects().length) { l[i].click(); return 'ok'; }
			  }
			  var p = document.querySelector('.html5-video-player');
			  if (p && p.classList.contains('ad-showing')) return 'wait';
			  return 'none';
			})()""";

	private static void skipAd(FermataWebView web) {
		web.evaluateJavascript(SKIP_AD_JS, r -> {
			if (r == null) return;
			if (r.contains("ok")) say(web, "Skipped ad", 2000);
			else if (r.contains("wait")) say(web, "This ad can't be skipped yet");
			else say(web, "There's no ad to skip");
		});
	}

	private static final String CAPTIONS_JS = """
			(function (want) {
			  var b = document.querySelector('.ytp-subtitles-button,button[aria-label*="ubtitles" i],' +
			    'button[aria-label*="aptions" i],button[aria-label^="CC" i],.ytm-closed-captioning-button button');
			  if (!b) return 'none';
			  var p = b.getAttribute('aria-pressed');
			  if (p === null) { b.click(); return 'toggled'; }
			  if ((p === 'true') === want) return 'same';
			  b.click();
			  return 'ok';
			})(__WANT__)""";

	private static void captions(FermataWebView web, boolean on) {
		web.evaluateJavascript(CAPTIONS_JS.replace("__WANT__", String.valueOf(on)), r -> {
			if (r == null) return;
			String w = on ? "on" : "off";
			if (r.contains("none")) say(web, "I couldn't find the captions button");
			else if (r.contains("same")) say(web, "Captions are already " + w);
			else if (r.contains("toggled")) say(web, "Toggled captions");
			else say(web, "Captions " + w, 2000);
		});
	}

	private static final String QUALITY_JS = """
			(function (want) {
			  var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
			  if (!p || !p.getAvailableQualityLevels) return 'none';
			  if (want === 0) {
			    try { p.setPlaybackQualityRange('auto'); } catch (e) {}
			    try { p.setPlaybackQuality('auto'); } catch (e) {}
			    return 'auto';
			  }
			  var names = {144: 'tiny', 240: 'small', 360: 'medium', 480: 'large', 720: 'hd720', 1080: 'hd1080',
			    1440: 'hd1440', 2160: 'hd2160'};
			  var heights = [144, 240, 360, 480, 720, 1080, 1440, 2160];
			  var avail = p.getAvailableQualityLevels() || [];
			  var pick = 0;
			  for (var i = 0; i < heights.length; i++) {
			    if (heights[i] <= want && avail.indexOf(names[heights[i]]) >= 0) pick = heights[i];
			  }
			  if (!pick) return 'unavailable';
			  try { p.setPlaybackQualityRange(names[pick], names[pick]); } catch (e) {}
			  try { p.setPlaybackQuality(names[pick]); } catch (e) {}
			  return 'q' + pick + (pick === want ? '' : 'x');
			})(__WANT__)""";

	/** 0 = auto, or the height in pixels; -1 if it's not a quality. */
	private static int parseQuality(String s) {
		s = s.trim().replaceAll(" ?p$", "").replace("-", " ").trim();
		switch (s) {
			case "auto": case "automatic": return 0;
			case "4k": case "four k": case "ultra hd": return 2160;
			case "full hd": return 1080;
			case "hd": return 720;
			case "ten eighty": return 1080;
			case "seven twenty": return 720;
			case "four eighty": return 480;
			case "three sixty": return 360;
			case "two forty": return 240;
			case "one forty four": return 144;
			case "fourteen forty": return 1440;
			case "twenty one sixty": return 2160;
			default: break;
		}
		if (s.matches("\\d{3,4}")) {
			int q = Integer.parseInt(s);
			return (q == 144 || q == 240 || q == 360 || q == 480 || q == 720 || q == 1080 || q == 1440 || q == 2160) ?
					q : -1;
		}
		return -1;
	}

	private static void quality(FermataWebView web, int q) {
		web.evaluateJavascript(QUALITY_JS.replace("__WANT__", String.valueOf(q)), r -> {
			if (r == null) return;
			if (r.contains("none")) {
				say(web, "No video player found");
			} else if (r.contains("unavailable")) {
				say(web, "That quality isn't available");
			} else if (r.contains("auto")) {
				say(web, "Quality auto", 2000);
			} else {
				Matcher m = Pattern.compile("q(\\d+)(x?)").matcher(r);
				if (m.find()) {
					say(web, ("x".equals(m.group(2)) ? "Closest available: " : "Quality ") + m.group(1) + "p", 2500);
				}
			}
		});
	}

	private static final String LIKE_JS = """
			(function (want) {
			  var b = document.querySelector('like-button-view-model button,ytm-like-button-renderer button');
			  if (!b) {
			    var l = document.querySelectorAll('button[aria-label]');
			    for (var i = 0; i < l.length; i++) {
			      var a = l[i].getAttribute('aria-label').toLowerCase();
			      if (a.indexOf('dislike') >= 0) continue;
			      if (a.indexOf('like this video') >= 0 || /^(?:un)?like\\b/.test(a)) { b = l[i]; break; }
			    }
			  }
			  if (!b) return 'none';
			  var on = b.getAttribute('aria-pressed') === 'true';
			  if (on === want) return want ? 'already' : 'notliked';
			  b.click();
			  return 'ok';
			})(__WANT__)""";

	private static void like(FermataWebView web, boolean like) {
		web.evaluateJavascript(LIKE_JS.replace("__WANT__", String.valueOf(like)), r -> {
			if (r == null) return;
			if (r.contains("none")) say(web, "I couldn't find the like button");
			else if (r.contains("already")) say(web, "Already liked");
			else if (r.contains("notliked")) say(web, "You haven't liked this");
			else say(web, like ? "Liked" : "Like removed", 2000);
		});
	}

	private static final String SAVE_BUTTON_JS = """
			(function () {
			  var l = document.querySelectorAll('button,[role=button]');
			  for (var i = 0; i < l.length; i++) {
			    var t = ((l[i].getAttribute('aria-label') || '') + ' ' + (l[i].textContent || '')).toLowerCase()
			      .replace(/\\s+/g, ' ').trim();
			    if (!l[i].getClientRects().length) continue;
			    if (t === 'save' || t.indexOf('save to playlist') >= 0 || /^save save/.test(t)) {
			      l[i].click();
			      return 'ok';
			    }
			  }
			  return 'none';
			})()""";

	private static final String WATCH_LATER_JS = """
			(function () {
			  var l = document.querySelectorAll('ytm-playlist-add-to-option-renderer,yt-list-item-view-model,' +
			    '[role=checkbox],[role=menuitemcheckbox],[role=option],li,button');
			  for (var i = 0; i < l.length; i++) {
			    var t = (l[i].textContent || '').toLowerCase().replace(/\\s+/g, ' ').trim();
			    if (t.indexOf('watch later') === 0 && t.length < 40) {
			      if (l[i].getAttribute('aria-checked') === 'true') return 'already';
			      l[i].click();
			      return 'ok';
			    }
			  }
			  return 'none';
			})()""";

	private static void watchLater(FermataWebView web) {
		web.evaluateJavascript(SAVE_BUTTON_JS, r -> {
			if ((r == null) || r.contains("none")) {
				say(web, "I couldn't find the save button. Are you signed in?");
				return;
			}
			web.postDelayed(() -> web.evaluateJavascript(WATCH_LATER_JS, r2 -> {
				if (r2 == null) return;
				if (r2.contains("already")) say(web, "Already in Watch later");
				else if (r2.contains("ok")) say(web, "Saved to Watch later", 2500);
				else say(web, "I couldn't find Watch later in the list");
			}), 1000);
		});
	}

	private static void videoButton(FermataWebView web, boolean next) {
		String sel = next ? ".ytp-next-button,button[aria-label^=\"Next\"],.player-control-next-button" :
				".ytp-prev-button,button[aria-label^=\"Previous\"],.player-control-prev-button";
		web.evaluateJavascript("(function () { var b = document.querySelector('" + sel.replace("\"", "\\\"") +
				"'); if (b) { b.click(); return 'ok'; } return 'none'; })()", r -> {
			if ((r != null) && r.contains("none")) say(web, next ? "There's no next video" : "There's no previous video");
		});
	}

	// ---------------------------------------------------------------------------------------------
	// Browsing
	// ---------------------------------------------------------------------------------------------

	private static void goHome(FermataWebView web) {
		String url = "https://www.google.com";
		WebBrowserAddon a = web.getAddon();

		// A bookmark called "home" (or "homepage", "start page") is the home page
		if (a != null) {
			for (Map.Entry<String, String> e : a.getBookmarks().entrySet()) {
				String name = e.getValue();
				if (name == null) continue;
				name = name.trim().toLowerCase(Locale.ROOT);
				if (name.equals("home") || name.equals("homepage") || name.equals("home page") ||
						name.equals("start page")) {
					url = e.getKey();
					break;
				}
			}
		}

		say(web, "Going home", 2000);
		web.loadUrl(url);
	}

	/** dir: 1 = bigger, -1 = smaller, 0 = back to normal. */
	private static void zoom(FermataWebView web, int dir) {
		WebSettings s = web.getSettings();
		int z = (dir == 0) ? 100 : Math.max(50, Math.min(300, s.getTextZoom() + dir * 20));
		s.setTextZoom(z);
		say(web, "Zoom " + z + " percent", 2000);
	}

	/** on: null = switch. */
	private static void desktop(FermataWebView web, Boolean on) {
		WebBrowserAddon a = web.getAddon();

		if ((a == null) || (web.getClass() != FermataWebView.class)) {
			say(web, "Desktop mode isn't available on this tab");
			return;
		}

		boolean v = (on == null) ? !a.isDesktopVersion() : on;
		if (a.isDesktopVersion() == v) {
			say(web, "Desktop mode is already " + (v ? "on" : "off"));
			return;
		}

		a.setDesktopVersion(v); // the page is reloaded
		say(web, v ? "Desktop mode on" : "Desktop mode off", 3000);
	}

	private static void find(FermataWebView web, String q) {
		web.setFindListener((active, count, done) -> {
			if (!done) return;
			if (count == 0) say(web, "No matches for " + q, 3000);
			else say(web, "Match " + (active + 1) + " of " + count, 2500);
		});
		web.findAllAsync(q);
	}

	private static void findStep(FermataWebView web, boolean next) {
		web.findNext(next);
	}

	private static void findClear(FermataWebView web) {
		web.setFindListener(null);
		web.clearMatches();
		show(web, "Find cleared", 2000);
	}

	private static final String NEXT_PAGE_JS = """
			(function () {
			  function vis(e) { return e.getClientRects().length > 0; }
			  var re = /^(?:next(?: page)?|older(?: posts| entries| stories)?|[\\u203a\\u00bb\\u2192>]|next ?[\\u203a\\u00bb\\u2192>]|[\\u203a\\u00bb\\u2192>] ?next)$/i;
			  var l = document.querySelectorAll('a[rel~=next][href],a[href],button,[role=button],[role=link]');
			  for (var i = 0; i < l.length; i++) {
			    if (!vis(l[i])) continue;
			    var t = (l[i].getAttribute('aria-label') || l[i].textContent || l[i].title || '')
			      .replace(/\\s+/g, ' ').trim();
			    if ((l[i].matches && l[i].matches('a[rel~=next]')) || re.test(t) || /next (?:page|results)/i.test(t)) {
			      try { l[i].scrollIntoView({block: 'center'}); } catch (e) {}
			      l[i].click();
			      return 'ok';
			    }
			  }
			  var k = document.querySelector('link[rel=next][href]');
			  if (k) { location.href = k.href; return 'ok'; }
			  return 'none';
			})()""";

	private static final String LOAD_MORE_JS = """
			(function () {
			  var re = /^(?:(?:load|show|see|view|get) more(?: (?:results|stories|posts|comments|videos|items|replies))?|more (?:results|stories|posts))$/i;
			  var l = document.querySelectorAll('button,[role=button],a[href],a');
			  for (var i = 0; i < l.length; i++) {
			    if (!l[i].getClientRects().length) continue;
			    var t = (l[i].getAttribute('aria-label') || l[i].textContent || '').replace(/\\s+/g, ' ').trim();
			    if (re.test(t)) {
			      try { l[i].scrollIntoView({block: 'center'}); } catch (e) {}
			      l[i].click();
			      return 'ok';
			    }
			  }
			  window.scrollTo(0, Math.max(document.documentElement.scrollHeight, document.body ? document.body.scrollHeight : 0));
			  return 'scrolled';
			})()""";

	private static void nextPage(FermataWebView web) {
		web.markTrustedTap();
		web.evaluateJavascript(NEXT_PAGE_JS, r -> {
			if (r == null) return;
			if (r.contains("ok")) say(web, "Next page", 2000);
			else say(web, "I couldn't find a next page link");
		});
	}

	private static void loadMore(FermataWebView web) {
		web.markTrustedTap();
		web.evaluateJavascript(LOAD_MORE_JS, r -> {
			if (r == null) return;
			if (r.contains("scrolled")) say(web, "Scrolled to the bottom to load more", 2500);
			else say(web, "Loading more", 2000);
		});
	}
}
