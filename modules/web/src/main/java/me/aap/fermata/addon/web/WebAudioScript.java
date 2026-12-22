package me.aap.fermata.addon.web;

/**
 * Script injected into the pages of the web browser tab (not YouTube). It reports whether a page is
 * playing audio/video, so that Fermata can tell the system (the car) that it is playing, and it can
 * pause that playback, so that the browser tab and YouTube never play at the same time.
 */
final class WebAudioScript {
	static final String JS_INTERFACE = "FermataWebAudio";

	static final String SCRIPT = """
			(function() {
			  if (window.__fermataAudio) return;
			  window.__fermataAudio = true;
			  var id = Math.random().toString(36).slice(2);
			  var active = [];
			  var last = null;
			  function playingNow(m) {
			    return !m.paused && !m.ended && !m.muted && m.volume > 0;
			  }
			  function report() {
			    active = active.filter(function(m) { return m.isConnected; });
			    var any = false;
			    for (var i = 0; i < active.length; i++) if (playingNow(active[i])) any = true;
			    var s = any ? 1 : 0;
			    if (s === last) return;
			    last = s;
			    try { window.FermataWebAudio.state(id, s); } catch (e) {}
			  }
			  function onEvent(e) {
			    var m = e.target;
			    if (!m || (m.tagName !== 'VIDEO' && m.tagName !== 'AUDIO')) return;
			    var i = active.indexOf(m);
			    if (e.type === 'playing') {
			      if (i < 0) active.push(m);
			    } else if (e.type === 'emptied') {
			      if (i >= 0) active.splice(i, 1);
			    }
			    report();
			  }
			  // Pauses everything this page (and its frames) plays: the app asks for it when something else,
			  // e.g. YouTube, takes over the audio
			  var PAUSE_MSG = '__fermata_pause_audio__';
			  function pauseAll() {
			    var list = active.slice();
			    var all = document.querySelectorAll('video,audio');
			    for (var i = 0; i < all.length; i++) if (list.indexOf(all[i]) < 0) list.push(all[i]);
			    for (var j = 0; j < list.length; j++) {
			      try { if (!list[j].paused) list[j].pause(); } catch (e) {}
			    }
			    var frames = document.querySelectorAll('iframe');
			    for (var k = 0; k < frames.length; k++) {
			      try { frames[k].contentWindow.postMessage(PAUSE_MSG, '*'); } catch (e) {}
			    }
			  }
			  window.__fermataPauseAudio = pauseAll;
			  // Only the parent frame (or the page itself) may ask a frame to pause
			  window.addEventListener('message', function(e) {
			    if ((e.data === PAUSE_MSG) && ((e.source === window.parent) || (e.source === window))) pauseAll();
			  });
			  ['playing', 'pause', 'ended', 'emptied', 'volumechange'].forEach(function(t) {
			    document.addEventListener(t, onEvent, true);
			  });
			  // Injected late (no document-start scripts): report what is already playing
			  var existing = document.querySelectorAll('video,audio');
			  for (var i = 0; i < existing.length; i++) active.push(existing[i]);
			  report();
			  window.addEventListener('pagehide', function() {
			    last = null;
			    try { window.FermataWebAudio.state(id, -1); } catch (e) {}
			  });
			})();
			""";

	private WebAudioScript() {}
}
