package me.aap.fermata.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import me.aap.utils.pref.BasicPreferenceStore;
import me.aap.utils.pref.PreferenceStore;

/**
 * Preference storage tests: learning, confidence growth, deletion, disabling learning and
 * clearing - with the same preference store the app uses (BasicPreferenceStore in tests,
 * SharedPreferenceStore at runtime; the AiMemory logic is identical for both).
 */
public class AiMemoryTest {

	private static AiMemory newMemory() {
		return new AiMemory(new BasicPreferenceStore());
	}

	@Test
	public void confidenceGrowsWithRepetition() throws Exception {
		AiMemory m = newMemory();
		m.recordPlay("Fip", null, "electronic", null);
		float c1 = m.all().get(0).confidence;
		m.recordPlay("Fip", null, "electronic", null);
		m.recordPlay("Fip", null, "electronic", null);
		float c3 = m.top(AiMemory.Kind.TRACK, 5).get(0).confidence;
		assertTrue(c3 > c1);
		assertTrue(c3 <= 0.99f);
	}

	@Test
	public void genresAndArtistsLearned() throws Exception {
		AiMemory m = newMemory();
		m.recordPlay("Relaxing beats", "Enigma", "chillout", null);
		assertEquals(3, m.all().size()); // artist + genre + track
		assertEquals("Enigma", m.top(AiMemory.Kind.ARTIST, 1).get(0).display);
		assertEquals("chillout", m.top(AiMemory.Kind.GENRE, 1).get(0).display);
	}

	@Test
	public void forgetRemovesOnlyTheEntry() throws Exception {
		AiMemory m = newMemory();
		m.recordPlay("News channel", null, null, AiMemory.Kind.CHANNEL);
		m.recordPlay("Jazz night", null, "jazz", null);
		assertTrue(m.forget("jazz night"));
		assertEquals(2, m.all().size()); // artist(null)+genre(jazz) for Jazz night removed only TRACK+CHANNEL remain
	}

	@Test
	public void clearAll() throws Exception {
		AiMemory m = newMemory();
		m.recordPlay("x", "y", "z", null);
		m.addHistory("play", "x");
		m.clear(true);
		assertEquals(0, m.size());
		assertTrue(m.getHistory(10).isEmpty());
	}

	@Test
	public void learningCanBeDisabled() throws Exception {
		AiMemory m = newMemory();
		m.setLearningEnabled(false);
		m.recordPlay("x", null, null, null);
		assertEquals(0, m.size());
		m.addHistory("play", "x"); // history is kept separately from learning
		assertEquals(1, m.getHistory(10).size());
	}

	@Test
	public void rejectedContentScoresLower() throws Exception {
		AiMemory m = newMemory();
		m.recordPlay("Podcast A", null, null, null);
		m.recordPlay("Podcast B", null, null, null);
		m.recordRejection("Podcast A");
		m.recordRejection("Podcast A");
		float a = -1, b = -1;
		for (AiMemory.Entry e : m.all()) {
			if (e.display.equals("Podcast A")) a = e.score();
			if (e.display.equals("Podcast B")) b = e.score();
		}
		assertTrue(b > a);
	}

	@Test
	public void matchFindsBySubstring() throws Exception {
		AiMemory m = newMemory();
		m.recordPlay("Classic rock hits", null, "rock", null);
		assertNotNull(m.match("classic rock"));
	}

	@Test
	public void historyCapped() throws Exception {
		AiMemory m = newMemory();
		for (int i = 0; i < 150; i++) m.addHistory("ask", "q" + i);
		assertEquals(100, m.getHistory(200).size());
	}

	@Test
	public void survivesRestart() throws Exception {
		// The same underlying store simulates an app restart (prefs are persistent at runtime)
		PreferenceStore store = new BasicPreferenceStore();
		AiMemory m1 = new AiMemory(store);
		m1.recordPlay("Survivor", null, "rock", null);
		m1.addHistory("play", "Survivor");

		AiMemory m2 = new AiMemory(store);
		assertEquals(2, m2.size()); // track + genre (no artist in this test)
		assertEquals("Survivor", m2.top(AiMemory.Kind.TRACK, 1).get(0).display);
		assertEquals(2, m2.getHistory(10).size()); // one from recordPlay, one explicit
	}

	@Test
	public void serializationRoundTrip() throws Exception {
		assertTrue(AiMemory.deserialize(AiMemory.serialize(java.util.Collections.emptyList())).isEmpty());
		assertFalse("{}".equals(AiMemory.serialize(java.util.Collections.singletonList(
				new AiMemory.Entry(AiMemory.Kind.GENRE, "rock|n roll", "Rock|n Roll", 0.5f, 3, 1, 42)))));
	}
}
