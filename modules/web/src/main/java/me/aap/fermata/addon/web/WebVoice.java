package me.aap.fermata.addon.web;

import static me.aap.fermata.addon.web.FermataJsInterface.JS_DICTATE;
import static me.aap.fermata.addon.web.FermataJsInterface.JS_EVENT;
import static me.aap.fermata.addon.web.FermataJsInterface.JS_VOICE_CONTROL;

import android.content.Context;
import android.media.AudioManager;
import android.net.Uri;
import android.webkit.WebBackForwardList;
import android.webkit.WebHistoryItem;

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
	private static final String AMOUNT = "(?: ([a-z0-9]+))?(?: (seconds?|secs?|minutes?|mins?))?$";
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
		runParts(web, split(t, youtube, extraKnown), 0, single);
	}

	private static void runParts(FermataWebView web, List<String> parts, int i, Predicate<String> single) {
		if (i >= parts.size()) return;
		String p = parts.get(i);

		if (!single.test(p)) {
			show(web, "Didn't understand: " + p, 4000);
			speak(web, "Sorry, I didn't understand");
			return;
		}

		// Give this command time to take effect (a page to load...) before the next one
		if (i + 1 < parts.size()) {
			web.postDelayed(() -> afterLoad(web, () -> runParts(web, parts, i + 1, single), 0), 900);
		}
	}

	private static void afterLoad(FermataWebView web, Runnable r, int n) {
		if ((web.getProgress() >= 100) || (n >= 32)) web.postDelayed(r, 400);
		else web.postDelayed(() -> afterLoad(web, r, n + 1), 250);
	}

	/**
	 * Splits "a and b" only where both sides are commands, so that "search for cats and dogs" stays one.
	 */
	private static List<String> split(String t, boolean youtube, Predicate<String> extraKnown) {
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
			if (isKnown(left, youtube, extraKnown) && isKnown(right, youtube, extraKnown)) {
				out.add(left);
				out.addAll(split(right, youtube, extraKnown));
				return out;
			}
		}

		out.add(t);
		return out;
	}

	/** Tells whether the (cleaned) text is a command that run() or the caller handles. */
	private static boolean isKnown(String t, boolean youtube, Predicate<String> extraKnown) {
		if ((extraKnown != null) && extraKnown.test(t)) return true;
		if (TabVoiceCommand.parse(t) != null) return true;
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
			web.evaluateJavascript("window.__fermataDict && window.__fermataDict.insert(" +
					JSONObject.quote(text) + ");", null);
		});
	}

	private static void listen(FermataWebView web, Consumer<String> consumer) {
		web.post(() -> {
			MainActivityDelegate a = MainActivityDelegate.get(web.getContext());
			a.getMediaSessionCallback().reassertFocus();
			WebSpeech.stop(); // or the microphone would hear it
			show(web, "Listening...", 15000);
			busy(web, true);
			a.startSpeechRecognizer(null, false).main().onCompletion((q, err) -> {
				busy(web, false);
				if (err != null) {
					Log.e(err, "Speech recognition failed");
					say(web, "Voice recognition failed");
				} else if ((q == null) || q.isEmpty() || q.get(0).isBlank()) {
					say(web, "Didn't catch that");
				} else {
					consumer.accept(q.get(0));
				}
			});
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

	private static void busy(FermataWebView web, boolean busy) {
		web.evaluateJavascript("window.__fermataDict && window.__fermataDict.busy(" + busy + ");", null);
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
		if (TabVoiceCommand.run(MainActivityDelegate.get(web.getContext()), t)) return true;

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

		if ((unit != null) && unit.startsWith("min")) n *= 60;
		n = Math.min(n, 3600);
		int delta = dir * n;
		media(web, "var t = v.currentTime + (" + delta + "); var max = isFinite(v.duration) ? v.duration : t;" +
				" v.currentTime = Math.max(0, Math.min(max, t));", ((dir > 0) ? "Forward " : "Back ") + n + " seconds");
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

	/** Says the text, if the spoken feedback is turned on. */
	public static void speak(FermataWebView web, String text) {
		WebBrowserAddon a = web.getAddon();
		if ((a != null) && a.isVoiceFeedback()) WebSpeech.speak(web.getContext(), text);
	}

	/** Reads the text out, whatever the spoken feedback setting is: the person asked for it. */
	private static void readAloud(FermataWebView web, String text) {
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
			else say(web, t, 6000);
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

	private static void readHeadlines(FermataWebView web, boolean youtube) {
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
}
