package me.aap.fermata.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import me.aap.utils.async.FutureSupplier;
import me.aap.utils.pref.BasicPreferenceStore;

/**
 * Command validation + execution tests against fake controller implementations. These verify
 * the validation rules and honest failure reporting; the real-integration behavior of the
 * same interfaces is covered by FermataControllers (see TESTING.md).
 */
public class CommandExecutorTest {

	private static final class FakePlayback implements AssistantControls.PlaybackControl {
		final AtomicInteger played = new AtomicInteger();
		final AtomicInteger paused = new AtomicInteger();
		final AtomicInteger stopped = new AtomicInteger();
		final AtomicInteger next = new AtomicInteger();
		final AtomicInteger prev = new AtomicInteger();
		final AtomicInteger seeks = new AtomicInteger();
		final AtomicInteger seeksTo = new AtomicInteger();
		final AtomicInteger speedSet = new AtomicInteger();
		boolean playing;
		boolean seekable = true;
		float lastSpeed = 1f;
		int lastSeek;
		long lastSeekTo;

		@Override
		public void play() {
			played.incrementAndGet();
			playing = true;
		}

		@Override
		public void pause() {
			paused.incrementAndGet();
			playing = false;
		}

		@Override
		public void stop() {
			stopped.incrementAndGet();
			playing = false;
		}

		@Override
		public void next() {
			next.incrementAndGet();
		}

		@Override
		public void previous() {
			prev.incrementAndGet();
		}

		@Override
		public boolean seek(int seconds) {
			if (!seekable) return false;
			lastSeek = seconds;
			seeks.incrementAndGet();
			return true;
		}

		@Override
		public boolean seekTo(long seconds) {
			if (!seekable) return false;
			lastSeekTo = seconds;
			seeksTo.incrementAndGet();
			return true;
		}

		@Override
		public boolean setSpeed(float speed) {
			lastSpeed = speed;
			speedSet.incrementAndGet();
			return true;
		}

		@Override
		public boolean isPlaying() {
			return playing;
		}

		@Override
		public boolean hasCurrentItem() {
			return true;
		}

		@Override
		public String getCurrentTitle() {
			return "Test track";
		}

		@Override
		public String getCurrentArtist() {
			return null;
		}

		@Override
		public long getPosition() {
			return 0;
		}

		@Override
		public long getDuration() {
			return 0;
		}

		@Override
		public void playItem(me.aap.fermata.media.lib.MediaLib.PlayableItem item) {
			played.incrementAndGet();
		}

		@Override
		public boolean isSeekable() {
			return seekable;
		}
	}

	private static final class FakeAudio implements AssistantControls.AudioControl {
		int volumeDelta;
		int bass;
		int treble;
		int virt;
		boolean hasEq = true;

		@Override
		public boolean changeVolume(int delta) {
			volumeDelta = delta;
			return true;
		}

		@Override
		public int getVolumePercent() {
			return 50;
		}

		@Override
		public boolean hasEqualizer() {
			return hasEq;
		}

		@Override
		public boolean changeBass(int delta) {
			bass += delta;
			return true;
		}

		@Override
		public boolean changeTreble(int delta) {
			treble += delta;
			return true;
		}

		@Override
		public boolean changeVirtualizer(int delta) {
			virt += delta;
			return true;
		}

		@Override
		public List<String> supportedAudioTargets() {
			List<String> l = new ArrayList<>();
			if (hasEq) l.add("bass");
			return l;
		}
	}

	private static final class FakeApp implements AssistantControls.AppControl {
		String section;

		@Override
		public boolean showSection(String section) {
			this.section = section;
			return !"history".equals(section);
		}

		@Override
		public boolean isCarMode() {
			return false;
		}

		@Override
		public void showTransient(String text) {
		}
	}

	private FakePlayback playback;
	private FakeAudio audio;
	private FakeApp app;
	private CommandExecutor executor;
	private AiMemory memory;
	private ConversationManager conversation;

	@Before
	public void setUp() throws Exception {
		playback = new FakePlayback();
		audio = new FakeAudio();
		app = new FakeApp();
		memory = new AiMemory(new BasicPreferenceStore());
		conversation = new ConversationManager();
		RecommendationEngine rec = new RecommendationEngine(new AssistantControls.MediaSearchControl() {
			@Override
			public FutureSupplier<List<me.aap.fermata.media.lib.MediaLib.PlayableItem>> search(String query) {
				return me.aap.utils.async.Completed.completed(Collections.emptyList());
			}

			@Override
			public FutureSupplier<List<me.aap.fermata.media.lib.MediaLib.PlayableItem>> getFavorites() {
				return me.aap.utils.async.Completed.completed(Collections.emptyList());
			}

			@Override
			public FutureSupplier<List<me.aap.fermata.media.lib.MediaLib.PlayableItem>> getLocalMedia() {
				return me.aap.utils.async.Completed.completed(Collections.emptyList());
			}

			@Override
			public FutureSupplier<List<me.aap.fermata.media.lib.MediaLib.PlayableItem>> getPlaylists() {
				return me.aap.utils.async.Completed.completed(Collections.emptyList());
			}

			@Override
			public FutureSupplier<me.aap.fermata.media.lib.MediaLib.PlayableItem> getLastPlayed() {
				return me.aap.utils.async.Completed.completedNull();
			}

			@Override
			public FutureSupplier<List<me.aap.fermata.media.lib.MediaLib.PlayableItem>> getTvChannels() {
				return me.aap.utils.async.Completed.completed(Collections.emptyList());
			}

			@Override
			public boolean hasTv() {
				return false;
			}

			@Override
			public void toggleFavorite(me.aap.fermata.media.lib.MediaLib.PlayableItem item, boolean add) {
			}

			@Override
			public String getItemName(me.aap.fermata.media.lib.MediaLib.Item item) {
				return null;
			}

			@Override
			public String getItemArtist(me.aap.fermata.media.lib.MediaLib.Item item) {
				return null;
			}

			@Override
			public long getLastPosition(me.aap.fermata.media.lib.MediaLib.PlayableItem item) {
				return -1;
			}
		}, memory, new ContextManager(new ContextManager.Owner() {
			@Override
			public android.content.Context getContext() {
				return null;
			}

			@Override
			public boolean isPlaybackActive() {
				return false;
			}

			@Override
			public boolean getBooleanPref(me.aap.utils.pref.PreferenceStore.Pref<me.aap.utils.function.BooleanSupplier> pref) {
				return false;
			}

			@Override
			public int getIntPref(me.aap.utils.pref.PreferenceStore.Pref<me.aap.utils.function.IntSupplier> pref) {
				return 0;
			}
		}), () -> null);

		executor = new CommandExecutor(playback, newAssistantControls(), audio, app, rec, memory, conversation);
	}

	private AssistantControls.MediaSearchControl newAssistantControls() {
		return new AssistantControls.MediaSearchControl() {
			@Override
			public FutureSupplier<List<me.aap.fermata.media.lib.MediaLib.PlayableItem>> search(String query) {
				return me.aap.utils.async.Completed.completed(Collections.emptyList());
			}

			@Override
			public FutureSupplier<List<me.aap.fermata.media.lib.MediaLib.PlayableItem>> getFavorites() {
				return me.aap.utils.async.Completed.completed(Collections.emptyList());
			}

			@Override
			public FutureSupplier<List<me.aap.fermata.media.lib.MediaLib.PlayableItem>> getLocalMedia() {
				return me.aap.utils.async.Completed.completed(Collections.emptyList());
			}

			@Override
			public FutureSupplier<List<me.aap.fermata.media.lib.MediaLib.PlayableItem>> getPlaylists() {
				return me.aap.utils.async.Completed.completed(Collections.emptyList());
			}

			@Override
			public FutureSupplier<me.aap.fermata.media.lib.MediaLib.PlayableItem> getLastPlayed() {
				return me.aap.utils.async.Completed.completedNull();
			}

			@Override
			public FutureSupplier<List<me.aap.fermata.media.lib.MediaLib.PlayableItem>> getTvChannels() {
				return me.aap.utils.async.Completed.completed(Collections.emptyList());
			}

			@Override
			public boolean hasTv() {
				return false;
			}

			@Override
			public void toggleFavorite(me.aap.fermata.media.lib.MediaLib.PlayableItem item, boolean add) {
			}

			@Override
			public String getItemName(me.aap.fermata.media.lib.MediaLib.Item item) {
				return null;
			}

			@Override
			public String getItemArtist(me.aap.fermata.media.lib.MediaLib.Item item) {
				return null;
			}

			@Override
			public long getLastPosition(me.aap.fermata.media.lib.MediaLib.PlayableItem item) {
				return -1;
			}
		};
	}

	private static CommandExecutor.Outcome run(CommandExecutor ex, NluResult r) throws Exception {
		return ex.execute(r).get();
	}

	@Test
	public void pauseStopNextPrevious() throws Exception {
		run(executor, new NluResult(NluResult.Intent.PAUSE, "pause"));
		assertEquals(1, playback.paused.get());
		run(executor, new NluResult(NluResult.Intent.STOP, "stop"));
		assertEquals(1, playback.stopped.get());
		run(executor, new NluResult(NluResult.Intent.NEXT, "next"));
		assertEquals(1, playback.next.get());
		run(executor, new NluResult(NluResult.Intent.PREVIOUS, "previous"));
		assertEquals(1, playback.prev.get());
	}

	@Test
	public void seekValidation() throws Exception {
		assertTrue(run(executor, new NluResult(NluResult.Intent.SEEK,
				map(NluResult.SLOT_SECONDS, "30"), 1f, "x", true)).success);
		assertEquals(30, playback.lastSeek);
		// too far
		assertFalse(run(executor, new NluResult(NluResult.Intent.SEEK,
				map(NluResult.SLOT_SECONDS, "-99999"), 1f, "x", true)).success);
		// not seekable
		playback.seekable = false;
		assertFalse(run(executor, new NluResult(NluResult.Intent.SEEK,
				map(NluResult.SLOT_SECONDS, "30"), 1f, "x", true)).success);
		playback.seekable = true;
		// seek to within range
		assertTrue(run(executor, new NluResult(NluResult.Intent.SEEK_TO,
				map(NluResult.SLOT_SECONDS, "600"), 1f, "x", true)).success);
		assertEquals(600, playback.lastSeekTo);
		// negative absolute position rejected
		assertFalse(run(executor, new NluResult(NluResult.Intent.SEEK_TO,
				map(NluResult.SLOT_SECONDS, "-5"), 1f, "x", true)).success);
	}

	@Test
	public void speedValidation() throws Exception {
		assertTrue(run(executor, new NluResult(NluResult.Intent.SPEED,
				map(NluResult.SLOT_SPEED, "1.5"), 1f, "x", true)).success);
		assertEquals(1.5f, playback.lastSpeed, 0.01f);
		assertFalse(run(executor, new NluResult(NluResult.Intent.SPEED,
				map(NluResult.SLOT_SPEED, "50"), 1f, "x", true)).success);
		assertFalse(run(executor, new NluResult(NluResult.Intent.SPEED,
				map(NluResult.SLOT_SPEED, "0.1"), 1f, "x", true)).success);
		assertEquals(1.5f, playback.lastSpeed, 0.01f); // unchanged by rejected commands
	}

	@Test
	public void volumeValidation() throws Exception {
		assertTrue(run(executor, new NluResult(NluResult.Intent.VOLUME,
				map(NluResult.SLOT_VOLUME, "10"), 1f, "x", true)).success);
		assertEquals(10, audio.volumeDelta);
		assertFalse(run(executor, new NluResult(NluResult.Intent.VOLUME,
				map(NluResult.SLOT_VOLUME, "500"), 1f, "x", true)).success);
		assertEquals(10, audio.volumeDelta); // unchanged
	}

	@Test
	public void equalizerHonestFailure() throws Exception {
		assertTrue(run(executor, new NluResult(NluResult.Intent.EQUALIZER,
				map(NluResult.SLOT_EQ_TARGET, "bass", NluResult.SLOT_EQ_DELTA, "-1"), 1f, "x", true)).success);
		assertEquals(-1, audio.bass);
		// no effects available on the device → clear explanation, not a fake success
		audio.hasEq = false;
		CommandExecutor.Outcome o = run(executor, new NluResult(NluResult.Intent.EQUALIZER,
				map(NluResult.SLOT_EQ_TARGET, "bass", NluResult.SLOT_EQ_DELTA, "1"), 1f, "x", true));
		assertFalse(o.success);
		assertNotNull(o.spoken);
		assertEquals(-1, audio.bass);
	}

	@Test
	public void unsupportedSectionExplained() throws Exception {
		CommandExecutor.Outcome o = run(executor, new NluResult(NluResult.Intent.OPEN_SECTION,
				map(NluResult.SLOT_SECTION, "history"), 1f, "x", true));
		assertFalse(o.success);
		assertTrue(o.spoken.contains("not available"));
		assertEquals("history", app.section); // attempted
	}

	@Test
	public void iptvWithoutAddonExplained() throws Exception {
		CommandExecutor.Outcome o = run(executor, new NluResult(NluResult.Intent.IPTV_PROGRAMS,
				Collections.emptyMap(), 1f, "x", true));
		assertFalse(o.success);
		assertTrue(o.spoken.contains("IPTV"));
	}

	@Test
	public void denyClearsPending() throws Exception {
		conversation.setPending(NluResult.Intent.PLAY, "kind");
		run(executor, new NluResult(NluResult.Intent.DENY, "cancel"));
		assertFalse(conversation.hasPending());
	}

	@Test
	public void unknownExplains() throws Exception {
		CommandExecutor.Outcome o = run(executor, new NluResult(NluResult.Intent.UNKNOWN,
				Collections.emptyMap(), 0f, "x", true));
		assertFalse(o.success);
		assertTrue(o.spoken.length() > 10);
	}

	@Test
	public void chatWithoutProviderIsHonest() throws Exception {
		CommandExecutor.Outcome o = run(executor, new NluResult(NluResult.Intent.CHAT,
				Collections.emptyMap(), 1f, "what is the weather", true));
		assertFalse(o.success);
		assertTrue(o.spoken.contains("cloud"));
	}

	private static java.util.Map<String, String> map(String... kv) {
		java.util.Map<String, String> m = new java.util.HashMap<>();
		for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
		return m;
	}
}
