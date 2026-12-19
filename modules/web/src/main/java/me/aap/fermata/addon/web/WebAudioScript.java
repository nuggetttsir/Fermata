package me.aap.fermata.addon.web;

/**
 * Script injected into the pages of the web browser tab (not YouTube) that reports whether a page
 * is playing audio/video, so that the media session and the system volume controls know about it.
 * It also lets Fermata pause and resume the page's media from the session (media buttons).
 */
final class WebAudioScript {
	static final String JS_INTERFACE = "FermataWebAudio";

	/** Fill in __CMD__ with play or pause. */
	static final String COMMAND = "if (window.__fermataAudioCmd) window.__fermataAudioCmd('__CMD__');";

	static final String SCRIPT = """
			(function() {
			  if (window.__fermataAudio) return;
			  window.__fermataAudio = true;
			  var id = Math.random().toString(36).slice(2);
			  var active = [];
			  var resume = [];
			  var last = null;
			  function playingNow(m) {
			    return !m.paused && !m.ended && !m.muted && m.volume > 0;
			  }
			  function report() {
			    active = active.filter(function(m) { return m.isConnected; });
			    var any = false;
			    for (var i = 0; i < active.length; i++) if (playingNow(active[i])) any = true;
			    var s = any ? 1 : (active.length > 0 ? 0 : -1);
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
			  function cmd(c) {
			    if (c === 'pause') {
			      resume = [];
			      active.forEach(function(m) {
			        if (playingNow(m)) { resume.push(m); m.pause(); }
			      });
			    } else {
			      var list = resume.length ? resume : active;
			      list.forEach(function(m) {
			        if (m.paused && !m.ended) {
			          var p = m.play();
			          if (p && p.catch) p.catch(function() {});
			        }
			      });
			      resume = [];
			    }
			    var fr = document.getElementsByTagName('iframe');
			    for (var i = 0; i < fr.length; i++) {
			      try { fr[i].contentWindow.postMessage({fermataAudio: c}, '*'); } catch (e) {}
			    }
			  }
			  window.__fermataAudioCmd = cmd;
			  window.addEventListener('message', function(e) {
			    var d = e.data;
			    if (d && d.fermataAudio) cmd(d.fermataAudio);
			  });
			  window.addEventListener('pagehide', function() {
			    last = null;
			    try { window.FermataWebAudio.state(id, -1); } catch (e) {}
			  });
			})();
			""";

	private WebAudioScript() {}
}
