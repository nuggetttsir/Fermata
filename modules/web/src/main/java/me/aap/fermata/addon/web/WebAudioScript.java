package me.aap.fermata.addon.web;

/**
 * Script injected into the pages of the web browser tab (not YouTube). It only reports whether a
 * page is playing audio/video, so that Fermata can tell the system (the car) that it is playing.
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
			  ['playing', 'pause', 'ended', 'emptied', 'volumechange'].forEach(function(t) {
			    document.addEventListener(t, onEvent, true);
			  });
			  window.addEventListener('pagehide', function() {
			    last = null;
			    try { window.FermataWebAudio.state(id, -1); } catch (e) {}
			  });
			})();
			""";

	private WebAudioScript() {}
}
