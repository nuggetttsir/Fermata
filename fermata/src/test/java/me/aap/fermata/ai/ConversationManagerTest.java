package me.aap.fermata.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Conversation context tests: pending questions and ordinal references, the example from
 * the specification: "Find a podcast" → "Something educational" → "Play the second one".
 */
public class ConversationManagerTest {

	@Test
	public void pendingQuestionAnswered() throws Exception {
		ConversationManager cm = new ConversationManager();
		cm.addUserTurn("Find a podcast");
		// The assistant asks: "What kind of podcast would you like?"
		cm.setPending(NluResult.Intent.PLAY, NluResult.SLOT_KIND);

		ConversationManager.Resolution r = cm.resolve("Something educational");
		assertTrue(r.isDirect());
		assertNotNull(r.direct);
		assertEquals(NluResult.Intent.PLAY, r.direct.intent);
		assertEquals("something educational", r.direct.slot(NluResult.SLOT_QUERY));
		assertEquals("something educational", r.direct.slot(NluResult.SLOT_KIND));
	}

	@Test
	public void ordinalPicksFromLastResults() throws Exception {
		ConversationManager cm = new ConversationManager();
		cm.setLastResults(java.util.Arrays.asList("one", "two", "three"));

		ConversationManager.Resolution r = cm.resolve("Play the second one");
		assertTrue(r.isDirect());
		assertEquals("2", r.direct.slot(NluResult.SLOT_ORDINAL));

		r = cm.resolve("play 3");
		assertTrue(r.isDirect());
		assertEquals("3", r.direct.slot(NluResult.SLOT_ORDINAL));

		r = cm.resolve("the third one");
		assertTrue(r.isDirect());
		assertEquals("3", r.direct.slot(NluResult.SLOT_ORDINAL));
	}

	@Test
	public void ordinalOutOfRangeFallsBack() throws Exception {
		ConversationManager cm = new ConversationManager();
		cm.setLastResults(java.util.Collections.singletonList("only"));
		ConversationManager.Resolution r = cm.resolve("play the fifth one");
		assertFalse(r.isDirect());
	}

	@Test
	public void normalUtteranceNotRewritten() throws Exception {
		ConversationManager cm = new ConversationManager();
		ConversationManager.Resolution r = cm.resolve("pause the music");
		assertFalse(r.isDirect());
		assertEquals("pause the music", r.utterance);
	}

	@Test
	public void pendingExpires() throws Exception {
		ConversationManager cm = new ConversationManager();
		cm.setPending(NluResult.Intent.PLAY, NluResult.SLOT_KIND);
		assertTrue(cm.hasPending());
		cm.clearPending();
		assertFalse(cm.hasPending());
		assertNull(cm.getPending());
	}

	@Test
	public void historyTrimmed() throws Exception {
		ConversationManager cm = new ConversationManager();
		for (int i = 0; i < 40; i++) cm.addUserTurn("t" + i);
		assertTrue(cm.getHistory().size() <= 12);
	}

	@Test
	public void clear() throws Exception {
		ConversationManager cm = new ConversationManager();
		cm.addUserTurn("hello");
		cm.setLastResults(java.util.Collections.singletonList("x"));
		cm.setPending(NluResult.Intent.PLAY, "kind");
		cm.clear();
		assertTrue(cm.getHistory().isEmpty());
		assertTrue(cm.getLastResults().isEmpty());
		assertFalse(cm.hasPending());
	}
}
