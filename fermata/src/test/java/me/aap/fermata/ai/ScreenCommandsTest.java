package me.aap.fermata.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class ScreenCommandsTest {

	@Test
	public void splitsSeveralCommands() {
		assertEquals(Arrays.asList("go to the YouTube tab", "search for Will Tennyson"),
				ScreenCommands.split("go to the YouTube tab and search for Will Tennyson"));
		assertEquals(Arrays.asList("open youtube", "search for will tennyson"),
				ScreenCommands.split("search YouTube for Will Tennyson"));
	}

	@Test
	public void keepsTitlesWithAndTogether() {
		assertEquals(Collections.singletonList("play Simon and Garfunkel"),
				ScreenCommands.split("play Simon and Garfunkel"));
	}

	@Test
	public void recognizesScreenCommands() {
		assertEquals("youtube", ScreenCommands.section("go to the YouTube tab"));
		assertEquals("down", ScreenCommands.scroll("scroll down"));
		assertNull(ScreenCommands.section("settings"));
	}
}
