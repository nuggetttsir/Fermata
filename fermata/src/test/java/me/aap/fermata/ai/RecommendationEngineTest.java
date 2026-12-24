package me.aap.fermata.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import me.aap.fermata.media.lib.MediaLib;
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.pref.BasicPreferenceStore;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;
import me.aap.utils.vfs.VirtualResource;

/**
 * Recommendation engine tests with fake library items: explainability, rejection avoidance,
 * offline behavior and interrupted-content preference.
 */
public class RecommendationEngineTest {

	private static final class FakeItem implements MediaLib.PlayableItem {
		final String id;
		final String name;
		final boolean video;
		final long duration;
		final long lastPos; // simulated last played position

		FakeItem(String id, String name, boolean video, long duration, long lastPos) {
			this.id = id;
			this.name = name;
			this.video = video;
			this.duration = duration;
			this.lastPos = lastPos;
		}

		@Override
		public String getId() {
			return id;
		}

		@Override
		public VirtualResource getResource() {
			return null;
		}

		@Override
		public String getName() {
			return name;
		}

		@Override
		public MediaLib getLib() {
			return null;
		}

		@Override
		public MediaLib.BrowsableItem getParent() {
			return null;
		}

		@Override
		public MediaLib.BrowsableItem getRoot() {
			return null;
		}

		@Override
		public me.aap.fermata.media.pref.PlayableItemPrefs getPrefs() {
			return null;
		}

		@Override
		public int getIcon() {
			return 0;
		}

		@Override
		public FutureSupplier<android.net.Uri> getIconUri() {
			return Completed.completedNull();
		}

		@Override
		public FutureSupplier<android.support.v4.media.MediaDescriptionCompat> getMediaDescription() {
			return Completed.completedNull();
		}

		@Override
		public FutureSupplier<android.support.v4.media.MediaMetadataCompat> getMediaData() {
			return Completed.completedNull();
		}

		@Override
		public boolean isVideo() {
			return video;
		}

		@Override
		public String getOrigId() {
			return id;
		}

		@Override
		public MediaLib.PlayableItem export(String exportId, MediaLib.BrowsableItem parent) {
			return this;
		}

		@Override
		public FutureSupplier<Long> getDuration() {
			return Completed.completed(duration);
		}

		@Override
		public boolean isLastPlayed() {
			return lastPos > 0;
		}
	}

	private AiMemory memory;
	private List<MediaLib.PlayableItem> items;
	private boolean online = true;
	private int sessionMinutes = 30;
	private String currentTitle = null;

	@Before
	public void setUp() throws Exception {
		memory = new AiMemory(new BasicPreferenceStore());
		items = new ArrayList<>();
	}

	private RecommendationEngine engine() {
		AssistantControls.MediaSearchControl search = new AssistantControls.MediaSearchControl() {
			@Override
			public FutureSupplier<List<MediaLib.PlayableItem>> search(String query) {
				return Completed.completed(Collections.emptyList());
			}

			@Override
			public FutureSupplier<List<MediaLib.PlayableItem>> getFavorites() {
				return Completed.completed(items);
			}

			@Override
			public FutureSupplier<List<MediaLib.PlayableItem>> getLocalMedia() {
				return Completed.completed(items);
			}

			@Override
			public FutureSupplier<List<MediaLib.PlayableItem>> getPlaylists() {
				return Completed.completed(items);
			}

			@Override
			public FutureSupplier<MediaLib.PlayableItem> getLastPlayed() {
				return Completed.completedNull();
			}

			@Override
			public FutureSupplier<List<MediaLib.PlayableItem>> getTvChannels() {
				return Completed.completed(Collections.emptyList());
			}

			@Override
			public boolean hasTv() {
				return false;
			}

			@Override
			public void toggleFavorite(MediaLib.PlayableItem item, boolean add) {
			}

			@Override
			public String getItemName(MediaLib.Item item) {
				return ((FakeItem) item).name;
			}

			@Override
			public String getItemArtist(MediaLib.Item item) {
				return null;
			}

			@Override
			public long getLastPosition(MediaLib.PlayableItem item) {
				return ((FakeItem) item).lastPos;
			}
		};
		ContextManager ctx = new ContextManager(new ContextManager.Owner() {
			@Override
			public android.content.Context getContext() {
				return null;
			}

			@Override
			public boolean isPlaybackActive() {
				return false;
			}

			@Override
			public boolean getBooleanPref(Pref<me.aap.utils.function.BooleanSupplier> pref) {
				return pref == AssistantPrefs.CONTEXT_ENABLED;
			}

			@Override
			public int getIntPref(Pref<me.aap.utils.function.IntSupplier> pref) {
				return sessionMinutes;
			}
		});
		return new RecommendationEngine(search, memory, ctx, () -> currentTitle);
	}

	@Test
	public void interruptedContentRankedFirst() throws Exception {
		items.addAll(Arrays.asList(
				new FakeItem("1", "Started podcast", false, 3_600_000L, 600_000L),
				new FakeItem("2", "Never played", false, 3_600_000L, 0L)));
		List<RecommendationEngine.Recommendation> recs = engine().recommend("", "").get();
		assertFalse(recs.isEmpty());
		assertEquals("Started podcast", recs.get(0).item.getName());
		assertNotNull(recs.get(0).reason);
		assertTrue(recs.get(0).reason.contains("stopped"));
	}

	@Test
	public void rejectedContentNotRecommended() throws Exception {
		memory.recordPlay("Rejected song", null, null, null);
		items.add(new FakeItem("1", "Rejected song", false, 0, 0));
		memory.recordRejection("Rejected song");
		memory.recordRejection("Rejected song");
		memory.recordRejection("Rejected song");
		List<RecommendationEngine.Recommendation> recs = engine().recommend("", "").get();
		for (RecommendationEngine.Recommendation r : recs) {
			assertFalse("Rejected content must not be recommended",
					r.item.getName().equals("Rejected song"));
		}
	}

	@Test
	public void offlineOnlyLocalItems() throws Exception {
		online = false;
		items.add(new FakeItem("1", "Local song", false, 0, 0));
		List<RecommendationEngine.Recommendation> recs = engine().recommend("", "").get();
		assertEquals(1, recs.size());
		assertTrue(recs.get(0).reason.contains("offline"));
	}

	@Test
	public void emptyLibraryExplains() throws Exception {
		List<RecommendationEngine.Recommendation> recs = engine().recommend("", "").get();
		assertTrue(recs.isEmpty());
	}

	@Test
	public void explanationsAlwaysPresent() throws Exception {
		memory.recordPlay("Track A", null, null, null);
		items.add(new FakeItem("1", "Track A", false, 0, 0));
		items.add(new FakeItem("2", "Track B", false, 0, 0));
		List<RecommendationEngine.Recommendation> recs = engine().recommend("", "").get();
		for (RecommendationEngine.Recommendation r : recs) {
			assertNotNull(r.reason);
			assertFalse(r.reason.isEmpty());
		}
	}

	@Test
	public void currentlyPlayingExcluded() throws Exception {
		items.add(new FakeItem("1", "Now playing", false, 0, 0));
		currentTitle = "Now playing";
		List<RecommendationEngine.Recommendation> recs = engine().recommend("", "").get();
		assertTrue(recs.isEmpty());
	}

	@Test
	public void shortSessionFavorsShortContent() throws Exception {
		sessionMinutes = 10;
		items.addAll(Arrays.asList(
				new FakeItem("1", "Short episode", false, 480_000L, 0),   // 8 min
				new FakeItem("2", "Long audiobook", false, 14_400_000L, 0))); // 240 min
		List<RecommendationEngine.Recommendation> recs = engine().recommend("", "").get();
		assertEquals("Short episode", recs.get(0).item.getName());
	}
}
