package me.aap.fermata.ai;

import java.util.Locale;

import me.aap.utils.function.BooleanSupplier;
import me.aap.utils.function.IntSupplier;
import me.aap.utils.function.Supplier;
import me.aap.utils.pref.PreferenceStore.Pref;

/**
 * Preferences of the AI assistant. All values live in the application preference store
 * ("fermata" SharedPreferences). Nothing sensitive is hardcoded: the cloud provider key,
 * URL and model are user preferences, never constants in the source code.
 *
 * @author Fermata AI assistant
 */
public interface AssistantPrefs {
	Pref<BooleanSupplier> ASSISTANT_ENABLED = Pref.b("AI_ASSISTANT_ENABLED", true);
	/** Cloud AI provider (optional). Offline rule-based understanding always stays available. */
	Pref<BooleanSupplier> CLOUD_ENABLED = Pref.b("AI_CLOUD_ENABLED", false);
	/** OpenAI-compatible chat completions endpoint. May point to any compatible service. */
	Pref<Supplier<String>> CLOUD_URL = Pref.s("AI_CLOUD_URL", "https://api.openai.com/v1/chat/completions");
	/** Secret - stored only in the app's private preferences, never in the source code. */
	Pref<Supplier<String>> CLOUD_KEY = Pref.s("AI_CLOUD_KEY", "");
	Pref<Supplier<String>> CLOUD_MODEL = Pref.s("AI_CLOUD_MODEL", "gpt-4o-mini");
	Pref<IntSupplier> CLOUD_TIMEOUT = Pref.i("AI_CLOUD_TIMEOUT", 10);
	/** Speak the assistant replies aloud. */
	Pref<BooleanSupplier> TTS_ENABLED = Pref.b("AI_TTS_ENABLED", true);
	/** Speech recognition language; empty means the system default. */
	Pref<Supplier<String>> STT_LANG = Pref.s("AI_STT_LANG", () -> Locale.getDefault().toLanguageTag());
	/** Remember what the user plays and likes. */
	Pref<BooleanSupplier> LEARNING_ENABLED = Pref.b("AI_LEARNING_ENABLED", true);
	/** Contextual behaviour (time of day, network, car, Bluetooth). */
	Pref<BooleanSupplier> CONTEXT_ENABLED = Pref.b("AI_CONTEXT_ENABLED", true);
	/** Expected listening session length, minutes - used to pick content of a fitting length. */
	Pref<IntSupplier> SESSION_MINUTES = Pref.i("AI_SESSION_MINUTES", 30);
	/** Estimated trip duration in minutes, when the user provides it (optional, no auto detection). */
	Pref<IntSupplier> TRIP_MINUTES = Pref.i("AI_TRIP_MINUTES", 0);
	/** Number of conversation turns kept in memory. */
	Pref<IntSupplier> MAX_HISTORY = Pref.i("AI_MAX_HISTORY", 20);
	/** Learned preferences, JSON. */
	Pref<Supplier<String>> MEMORY_JSON = Pref.s("AI_MEMORY_JSON", "{}");
	/** Interaction history, JSON. */
	Pref<Supplier<String>> INTERACTION_JSON = Pref.s("AI_INTERACTION_JSON", "[]");
}
