package me.aap.fermata.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;

/**
 * Provider architecture tests: offline default, cloud selection, graceful fallback on
 * cloud failures, and the honest offline chat behavior.
 */
public class ProviderFallbackTest {

	private static final class FakeProvider implements AiProvider {
		final String name;
		final boolean available;
		final boolean fail;
		final AtomicInteger calls = new AtomicInteger();

		FakeProvider(String name, boolean available, boolean fail) {
			this.name = name;
			this.available = available;
			this.fail = fail;
		}

		@Override
		public String getName() {
			return name;
		}

		@Override
		public boolean isAvailable() {
			return available;
		}

		@Override
		public FutureSupplier<NluResult> understand(String utterance, List<ConversationManager.Turn> history) {
			calls.incrementAndGet();
			if (fail) return Completed.failed(new java.io.IOException("cloud down"));
			return Completed.completed(new NluResult(NluResult.Intent.CHAT,
					Collections.singletonMap(NluResult.SLOT_REPLY, "cloud"), 1f, utterance, false));
		}

		@Override
		public FutureSupplier<String> chat(String utterance, List<ConversationManager.Turn> history) {
			if (fail) return Completed.failed(new java.io.IOException("cloud down"));
			return Completed.completed("cloud chat answer");
		}
	}

	@Test
	public void offlineByDefault() throws Exception {
		ProviderManager pm = new ProviderManager(n -> {
		});
		assertFalse(pm.isCloudActive());
		NluResult r = pm.understand("pause the music", Collections.emptyList()).get();
		assertEquals(NluResult.Intent.PAUSE, r.intent);
		assertTrue(r.offline);
		assertEquals("Offline rules", pm.activeName());
	}

	@Test
	public void cloudUsedWhenAvailable() throws Exception {
		ProviderManager pm = new ProviderManager(n -> {
		});
		FakeProvider p = new FakeProvider("Cloud", true, false);
		pm.setCloudProvider(p);
		assertTrue(pm.isCloudActive());
		NluResult r = pm.understand("whatever", Collections.emptyList()).get();
		assertFalse(r.offline);
		assertEquals(1, p.calls.get());
	}

	@Test
	public void fallbackToOfflineOnCloudFailure() throws Exception {
		ProviderManager pm = new ProviderManager(n -> {
		});
		pm.setCloudProvider(new FakeProvider("Cloud", true, true));
		NluResult r = pm.understand("pause", Collections.emptyList()).get();
		// The cloud failed - the offline engine took over and understood the command
		assertEquals(NluResult.Intent.PAUSE, r.intent);
		assertTrue(r.offline);
		assertEquals("Offline rules", pm.lastUsedName());
	}

	@Test
	public void fallbackToOfflineOnCloudUnknown() throws Exception {
		ProviderManager pm = new ProviderManager(n -> {
		});
		// A provider that answers UNKNOWN (cloud saw the request but did not recognize it)
		ProviderManager pm2 = new ProviderManager(n -> {
		});
		pm2.setCloudProvider(new AiProvider() {
			@Override
			public String getName() {
				return "Cloud";
			}

			@Override
			public boolean isAvailable() {
				return true;
			}

			@Override
			public FutureSupplier<NluResult> understand(String utterance, List<ConversationManager.Turn> history) {
				return Completed.completed(new NluResult(NluResult.Intent.UNKNOWN,
						Collections.emptyMap(), 0.1f, utterance, false));
			}
		});
		NluResult r = pm2.understand("next", Collections.emptyList()).get();
		assertEquals(NluResult.Intent.NEXT, r.intent);
	}

	@Test
	public void unavailableCloudIsNotCalled() throws Exception {
		ProviderManager pm = new ProviderManager(n -> {
		});
		FakeProvider p = new FakeProvider("Cloud", false, false);
		pm.setCloudProvider(p);
		assertFalse(pm.isCloudActive());
		pm.understand("stop", Collections.emptyList()).get();
		assertEquals(0, p.calls.get());
	}

	@Test
	public void offlineChatIsHonest() throws Exception {
		ProviderManager pm = new ProviderManager(n -> {
		});
		// No cloud provider configured: chat returns null (handled by the caller honestly)
		String reply = pm.chat("what is the weather", Collections.emptyList()).get();
		assertEquals(null, reply);
	}

	@Test
	public void cloudChatFailsGracefully() throws Exception {
		ProviderManager pm = new ProviderManager(n -> {
		});
		pm.setCloudProvider(new FakeProvider("Cloud", true, true));
		FutureSupplier<String> f = pm.chat("hello", Collections.emptyList());
		assertTrue(f.isFailed());
	}

	@Test
	public void engineChainReflectsState() throws Exception {
		ProviderManager pm = new ProviderManager(n -> {
		});
		assertEquals(1, pm.chain().size());
		pm.setCloudProvider(new FakeProvider("Cloud", true, false));
		assertEquals(2, pm.chain().size());
	}

	@Test
	public void offlineHandlesAllCoreIntents() throws Exception {
		ProviderManager pm = new ProviderManager(n -> {
		});
		String[] phrases = {"play", "pause", "resume where I left off", "stop", "next", "previous",
				"forward 30 seconds", "set speed to 1.5", "turn the bass down", "louder",
				"find relaxing music", "recommend something", "show my history", "what can you do"};
		for (String phrase : phrases) {
			NluResult r = pm.understand(phrase, Collections.emptyList()).get();
			assertTrue("Offline engine failed on: " + phrase,
					r.intent != NluResult.Intent.UNKNOWN);
		}
	}
}
