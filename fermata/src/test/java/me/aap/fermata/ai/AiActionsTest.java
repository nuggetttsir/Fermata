package me.aap.fermata.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Map;

import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;

/** The action list of the cloud AI: where each action goes and what it takes. */
public class AiActionsTest {

	private static final class Host implements AiActions.Host {
		boolean onPage;
		String did;

		@Override
		public boolean onPage() {
			return onPage;
		}

		@Override
		public FutureSupplier<String> media(NluResult.Intent intent, Map<String, String> slots) {
			did = "media " + intent + ' ' + slots;
			return Completed.completed(did);
		}

		@Override
		public FutureSupplier<String> screen(String command) {
			did = "screen " + command;
			return Completed.completed(did);
		}

		@Override
		public FutureSupplier<String> page(String command) {
			did = "page " + command;
			return Completed.completed(did);
		}

		@Override
		public FutureSupplier<String> customize(String action, String value, String kind) {
			did = "customize " + action + ' ' + value;
			return Completed.completed(did);
		}
	}

	private static String run(boolean onPage, String name, String value) {
		Host h = new Host();
		h.onPage = onPage;
		NluResult.Step s = new NluResult.Step(name, value, "");
		return (AiActions.get(name).run(h, s) == null) ? null : h.did;
	}

	@Test
	public void playbackFollowsWhatIsShown() {
		assertEquals("page pause", run(true, "pause", ""));
		assertEquals("media PAUSE {}", run(false, "pause", ""));
		assertEquals("page rewind 30 seconds", run(true, "seek", "-30"));
		assertEquals("media SEEK {seconds=30}", run(false, "seek", "+30"));
	}

	@Test
	public void valuesAreFilledIn() {
		assertEquals("page sleep timer 20 minutes", run(true, "sleep_timer", "20"));
		assertEquals("screen open youtube tab", run(false, "open_section", "youtube"));
		assertEquals("media VOLUME {volume=abs:40}", run(false, "set_volume", "40"));
	}

	@Test
	public void missingValueRunsNothing() {
		assertNull(run(true, "sleep_timer", ""));
		assertNull(run(false, "open_section", ""));
		assertNull(run(true, "seek", "a bit"));
	}

	@Test
	public void everyActionRunsWithAValue() {
		for (AiActions.Action a : AiActions.all()) {
			assertNotNull(a.name, run(true, a.name, "5"));
		}
	}
}
