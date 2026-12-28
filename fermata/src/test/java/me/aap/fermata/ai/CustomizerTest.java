package me.aap.fermata.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class CustomizerTest {

	private static final class App implements Customizer.Backend {
		boolean car;
		final Map<String, Object> values = new HashMap<>();
		List<String> tabs = new ArrayList<>(Arrays.asList("folders", "youtube", "menu"));
		Set<String> hidden = new LinkedHashSet<>();

		App() {
			values.put("theme false", 6);
			values.put("theme true", 0);
			values.put("text_size false", 1f);
			values.put("grid_view false", false);
		}

		@Override
		public boolean hasCar() {
			return true;
		}

		@Override
		public boolean inCar() {
			return car;
		}

		@Override
		public Object get(String id, boolean car) {
			return values.get(id + ' ' + car);
		}

		@Override
		public void set(String id, boolean car, Object value) {
			values.put(id + ' ' + car, value);
		}

		@Override
		public List<String> order(String area) {
			return new ArrayList<>(tabs);
		}

		@Override
		public Set<String> hidden(String area) {
			return new LinkedHashSet<>(hidden);
		}

		@Override
		public void layout(String area, List<String> order, Set<String> h) {
			tabs = new ArrayList<>(order);
			hidden = new LinkedHashSet<>(h);
		}
	}

	private final App app = new App();
	private final Customizer c = new Customizer();

	@Test
	public void settingsAreChecked() {
		assertTrue(c.set(app, "theme=Black", "").ok);
		assertEquals(3, app.values.get("theme false"));
		assertFalse(c.set(app, "theme=pink", "").ok);
		assertFalse(c.set(app, "api_key=x", "").ok);
		assertFalse(c.set(app, "text_size=huge", "").ok);
		assertFalse(c.set(app, "text_size", "").ok);
	}

	@Test
	public void numbersAreRelativeAndLimited() {
		c.set(app, "text_size=+0.2", "");
		assertEquals(1.2f, app.values.get("text_size false"));
		c.set(app, "text_size=50", "");
		assertEquals(2f, app.values.get("text_size false"));
	}

	@Test
	public void carScreenHasItsOwnValues() {
		c.set(app, "theme=light", "car");
		assertEquals(1, app.values.get("theme true"));
		assertEquals(6, app.values.get("theme false"));
		app.car = true;
		c.set(app, "theme=black", "");
		assertEquals(3, app.values.get("theme true"));
	}

	@Test
	public void undoTakesBackTheWholeRequest() {
		c.beginRequest();
		c.set(app, "grid_view=on", "");
		c.beginRequest();
		c.set(app, "theme=dark", "");
		c.show(app, "tabs:youtube", false);
		c.beginRequest();
		c.undo(app);
		assertEquals(6, app.values.get("theme false"));
		assertTrue(app.hidden.isEmpty());
		assertEquals(true, app.values.get("grid_view false"));
		c.undo(app);
		assertEquals(false, app.values.get("grid_view false"));
		assertFalse(c.undo(app).ok);
	}

	@Test
	public void itemsAreMovedAndHidden() {
		assertTrue(c.move(app, "tabs:YouTube=first").ok);
		assertEquals(Arrays.asList("youtube", "folders", "menu"), app.tabs);
		assertFalse(c.show(app, "tabs:menu", false).ok);
		assertFalse(c.show(app, "tabs:nothing", false).ok);
		assertTrue(c.show(app, "tabs:you tube", false).ok);
		assertTrue(app.hidden.contains("youtube"));
		c.show(app, "tabs:youtube", true);
		assertTrue(app.hidden.isEmpty());
	}
}
