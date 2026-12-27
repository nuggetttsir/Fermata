package me.aap.fermata.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;

/**
 * Tests of the cloud provider response parsing (no network involved): strict JSON schema,
 * markdown-fence tolerance, unknown intents and the reply slot.
 */
public class OpenAiProviderParseTest {

	private final OpenAiCompatProvider provider =
			new OpenAiCompatProvider(new OpenAiCompatProvider.Config() {
				@Override
				public boolean getBooleanPref(me.aap.utils.pref.PreferenceStore.Pref<me.aap.utils.function.BooleanSupplier> pref) {
					return false;
				}

				@Override
				public String getStringPref(me.aap.utils.pref.PreferenceStore.Pref<me.aap.utils.function.Supplier<String>> pref) {
					return "";
				}

				@Override
				public int getIntPref(me.aap.utils.pref.PreferenceStore.Pref<me.aap.utils.function.IntSupplier> pref) {
					return 0;
				}

				@Override
				public boolean isOnline() {
					return false;
				}

				@Override
				public FutureSupplier<String> postJson(String url, String json, int timeoutSec) {
					return Completed.completed("{}");
				}
			});

	/** Builds a full OpenAI-style chat-completions HTTP response envelope. */
	private static String response(String intent, String reply) throws org.json.JSONException {
		JSONObject slots = new JSONObject();
		slots.put("query", "jazz");
		JSONObject content = new JSONObject();
		content.put("intent", intent);
		content.put("slots", slots);
		content.put("reply", reply);
		JSONObject message = new JSONObject();
		message.put("message", new JSONObject().put("content", content.toString()));
		org.json.JSONArray choices = new org.json.JSONArray();
		choices.put(message);
		JSONObject root = new JSONObject();
		root.put("choices", choices);
		return root.toString();
	}

	@Test
	public void parsesPlainJson() throws Exception {
		NluResult r = provider.parse("play jazz", response("PLAY", "Here is jazz."));
		assertEquals(NluResult.Intent.PLAY, r.intent);
		assertEquals("jazz", r.slot(NluResult.SLOT_QUERY));
		assertEquals("Here is jazz.", r.slot(NluResult.SLOT_REPLY));
		assertFalse(r.offline);
	}

	@Test
	public void parsesMarkdownFencedJson() throws Exception {
		// Models often fence the JSON inside the message content
		JSONObject slots = new JSONObject();
		slots.put("query", "jazz");
		JSONObject content = new JSONObject();
		content.put("intent", "SEARCH");
		content.put("slots", slots);
		String fenced = "```json\n" + content + "\n```";
		JSONObject message = new JSONObject();
		message.put("message", new JSONObject().put("content", fenced));
		org.json.JSONArray choices = new org.json.JSONArray();
		choices.put(message);
		JSONObject root = new JSONObject();
		root.put("choices", choices);

		NluResult r = provider.parse("find jazz", root.toString());
		assertEquals(NluResult.Intent.SEARCH, r.intent);
		assertEquals("jazz", r.slot(NluResult.SLOT_QUERY));
	}

	@Test
	public void unknownIntentBecomesUnknown() throws Exception {
		NluResult r = provider.parse("blah", response("TOTALLY_WEIRD", null));
		assertEquals(NluResult.Intent.UNKNOWN, r.intent);
	}

	@Test
	public void lowercaseIntentAccepted() throws Exception {
		NluResult r = provider.parse("stop", response("stop", null));
		assertEquals(NluResult.Intent.STOP, r.intent);
	}

	@Test(expected = IllegalArgumentException.class)
	public void garbageRejected() throws Exception {
		provider.parse("x", "this is not json at all");
	}

	@Test
	public void systemPromptListsEveryAction() {
		for (AiActions.Action a : AiActions.all()) {
			assertTrue("Prompt misses action " + a.name,
					OpenAiCompatProvider.SYSTEM_PROMPT.contains("\n" + a.name + ": "));
		}
	}

	/** A response whose message content is the given JSON. */
	private static String envelope(String content) throws org.json.JSONException {
		JSONObject message = new JSONObject();
		message.put("message", new JSONObject().put("content", content));
		return new JSONObject().put("choices", new org.json.JSONArray().put(message)).toString();
	}

	@Test
	public void parsesSeveralActionsInOrder() throws Exception {
		NluResult r = provider.parse("some jazz, louder", envelope("{\"actions\":[" +
				"{\"name\":\"play\",\"value\":\"jazz\"},{\"name\":\"made_up\"}," +
				"{\"name\":\"volume_up\",\"value\":null}],\"reply\":\"ok\"}"));
		assertEquals(NluResult.Intent.ACTIONS, r.intent);
		assertEquals(2, r.steps.size());
		assertEquals("play", r.steps.get(0).name);
		assertEquals("jazz", r.steps.get(0).value);
		assertEquals("volume_up", r.steps.get(1).name);
		assertEquals("", r.steps.get(1).value);
	}

	@Test
	public void noActionsWithReplyIsChat() throws Exception {
		NluResult r = provider.parse("hi", envelope("{\"actions\":[],\"reply\":\"Hello.\"}"));
		assertEquals(NluResult.Intent.CHAT, r.intent);
		assertEquals("Hello.", r.slot(NluResult.SLOT_REPLY));
	}

	@Test
	public void completesGeminiSettings() {
		String url = OpenAiCompatProvider.endpoint("https://generativelanguage.googleapis.com");
		assertEquals("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", url);
		assertEquals("gemini-3.5-flash-lite", OpenAiCompatProvider.model(url, "v1beta"));
		assertEquals("gemini-3.8-flash", OpenAiCompatProvider.model(url, "models/gemini-3.8-flash"));
	}

	@Test
	public void completesOtherAddresses() {
		String full = "https://api.openai.com/v1/chat/completions";
		assertEquals(full, OpenAiCompatProvider.endpoint(full));
		assertEquals(full, OpenAiCompatProvider.endpoint("https://api.openai.com/v1/"));
		assertEquals(full, OpenAiCompatProvider.endpoint("api.openai.com"));
	}
}
