package me.aap.fermata.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;


/**
 * Natural-language intent recognition tests for the offline engine - all the example
 * requests of the assistant specification plus the everyday variants.
 */
public class RuleBasedNluTest {

	private static NluResult nlu(String text) throws Exception {
		return new RuleBasedNlu().understand(text, Collections.emptyList()).get();
	}

	@Test
	public void playFavoritesMusic() throws Exception {
		NluResult r = nlu("Play my favorite music.");
		assertEquals(NluResult.Intent.FAVORITES, r.intent);
		assertEquals("play", r.slot(NluResult.SLOT_FAV_ACTION));
		assertEquals("music", r.slot(NluResult.SLOT_KIND));
	}

	@Test
	public void pause() throws Exception {
		assertEquals(NluResult.Intent.PAUSE, nlu("Pause the music.").intent);
		assertEquals(NluResult.Intent.PAUSE, nlu("pause").intent);
		assertEquals(NluResult.Intent.PAUSE, nlu("hey, pause!").intent);
	}

	@Test
	public void findRelaxingMusic() throws Exception {
		NluResult r = nlu("Find some relaxing music");
		assertEquals(NluResult.Intent.PLAY, r.intent);
		assertEquals("relaxing", r.slot(NluResult.SLOT_QUERY));
		assertEquals("music", r.slot(NluResult.SLOT_KIND));
	}

	@Test
	public void nextEpisode() throws Exception {
		assertEquals(NluResult.Intent.NEXT, nlu("Play the next episode.").intent);
		assertEquals(NluResult.Intent.NEXT, nlu("skip this").intent);
	}

	@Test
	public void findLiveNewsChannels() throws Exception {
		NluResult r = nlu("Find live news channels");
		assertEquals(NluResult.Intent.PLAY, r.intent);
		assertEquals("news", r.slot(NluResult.SLOT_KIND));
	}

	@Test
	public void bassDown() throws Exception {
		NluResult r = nlu("Turn the bass down.");
		assertEquals(NluResult.Intent.EQUALIZER, r.intent);
		assertEquals("bass", r.slot(NluResult.SLOT_EQ_TARGET));
		assertEquals("-1", r.slot(NluResult.SLOT_EQ_DELTA));
	}

	@Test
	public void bassUp() throws Exception {
		NluResult r = nlu("boost the bass");
		assertEquals(NluResult.Intent.EQUALIZER, r.intent);
		assertEquals("bass", r.slot(NluResult.SLOT_EQ_TARGET));
		assertEquals("1", r.slot(NluResult.SLOT_EQ_DELTA));
	}

	@Test
	public void volume() throws Exception {
		NluResult r = nlu("Increase the volume.");
		assertEquals(NluResult.Intent.VOLUME, r.intent);
		assertEquals("10", r.slot(NluResult.SLOT_VOLUME));
		r = nlu("turn the volume down by 20");
		assertEquals("-20", r.slot(NluResult.SLOT_VOLUME));
		r = nlu("louder");
		assertEquals(NluResult.Intent.VOLUME, r.intent);
	}

	@Test
	public void resumeWhereLeftOff() throws Exception {
		assertEquals(NluResult.Intent.RESUME_LAST, nlu("Resume where I left off.").intent);
		assertEquals(NluResult.Intent.RESUME_LAST, nlu("play my last played").intent);
	}

	@Test
	public void recommendSomething() throws Exception {
		assertEquals(NluResult.Intent.RECOMMEND, nlu("Find something interesting to listen to.").intent);
		assertEquals(NluResult.Intent.RECOMMEND, nlu("recommend me something").intent);
		assertEquals(NluResult.Intent.RECOMMEND, nlu("what should I listen to").intent);
	}

	@Test
	public void favoriteIptvChannels() throws Exception {
		NluResult r = nlu("Show me my favorite IPTV channels");
		assertEquals(NluResult.Intent.FAVORITES, r.intent);
	}

	@Test
	public void seekForwardBack() throws Exception {
		NluResult r = nlu("forward two minutes");
		assertEquals(NluResult.Intent.SEEK, r.intent);
		assertEquals("120", r.slot(NluResult.SLOT_SECONDS));
		r = nlu("rewind 30 seconds");
		assertEquals(NluResult.Intent.SEEK, r.intent);
		assertEquals("-30", r.slot(NluResult.SLOT_SECONDS));
	}

	@Test
	public void speed() throws Exception {
		NluResult r = nlu("set speed to 1.5");
		assertEquals(NluResult.Intent.SPEED, r.intent);
		assertEquals("1.5", r.slot(NluResult.SLOT_SPEED));
		r = nlu("playback speed to 2");
		assertEquals("2.0", r.slot(NluResult.SLOT_SPEED));
	}

	@Test
	public void openSections() throws Exception {
		assertEquals("playlists", nlu("open playlists").slot(NluResult.SLOT_SECTION));
		assertEquals("tv", nlu("show tv channels").slot(NluResult.SLOT_SECTION));
		assertEquals("favorites", nlu("go to favorites").slot(NluResult.SLOT_SECTION));
		assertEquals("settings", nlu("open settings").slot(NluResult.SLOT_SECTION));
	}

	@Test
	public void memoryCommands() throws Exception {
		assertEquals("clear", nlu("clear everything you remember").slot(NluResult.SLOT_MEMORY_ACTION));
		assertEquals("show", nlu("what do you remember about me").slot(NluResult.SLOT_MEMORY_ACTION));
		assertEquals("forget", nlu("forget about jazz").slot(NluResult.SLOT_MEMORY_ACTION));
		assertEquals("jazz", nlu("forget about jazz").slot(NluResult.SLOT_SUBJECT));
	}

	@Test
	public void confirmDeny() throws Exception {
		assertEquals(NluResult.Intent.CONFIRM, nlu("yes").intent);
		assertEquals(NluResult.Intent.DENY, nlu("no").intent);
		assertEquals(NluResult.Intent.DENY, nlu("never mind").intent);
	}

	@Test
	public void helpAndHistory() throws Exception {
		assertEquals(NluResult.Intent.HELP, nlu("what can you do").intent);
		assertEquals(NluResult.Intent.HISTORY, nlu("show my history").intent);
	}

	@Test
	public void barePlayMeansResume() throws Exception {
		assertEquals(NluResult.Intent.RESUME, nlu("play").intent);
		assertEquals(NluResult.Intent.RESUME, nlu("unpause").intent);
		assertEquals(NluResult.Intent.RESUME, nlu("continue playing").intent);
	}

	@Test
	public void stop() throws Exception {
		assertEquals(NluResult.Intent.STOP, nlu("stop the music").intent);
		assertEquals(NluResult.Intent.STOP, nlu("stop").intent);
	}

	@Test
	public void previous() throws Exception {
		assertEquals(NluResult.Intent.PREVIOUS, nlu("previous track").intent);
		assertEquals(NluResult.Intent.PREVIOUS, nlu("go back").intent);
	}

	@Test
	public void unknownStaysUnknown() throws Exception {
		assertEquals(NluResult.Intent.UNKNOWN, nlu("what is the capital of France").intent);
	}

	@Test
	public void podcastSearch() throws Exception {
		NluResult r = nlu("find a podcast");
		assertEquals(NluResult.Intent.PLAY, r.intent);
		assertEquals("podcast", r.slot(NluResult.SLOT_KIND));
		assertEquals("podcast", r.slot(NluResult.SLOT_QUERY));
	}

	@Test
	public void numberParsing() throws Exception {
		assertEquals(30, RuleBasedNlu.toNumber("thirty"));
		assertEquals(25, RuleBasedNlu.toNumber("twenty five"));
		assertEquals(10, RuleBasedNlu.toNumber("a bit"));
		assertEquals(-1, RuleBasedNlu.toNumber("banana"));
	}

	@Test
	public void opensYoutubeTab() throws Exception {
		NluResult r = nlu("go on the YouTube tab");
		assertEquals(NluResult.Intent.OPEN_SECTION, r.intent);
		assertEquals("youtube", r.slot(NluResult.SLOT_SECTION));
	}

}
