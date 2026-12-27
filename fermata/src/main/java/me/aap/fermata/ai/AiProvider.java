package me.aap.fermata.ai;

import java.util.List;

import androidx.annotation.NonNull;

import me.aap.utils.async.FutureSupplier;

/**
 * A replaceable AI provider. Implementations turn an utterance plus conversation history into
 * an {@link NluResult}. A provider never executes anything by itself - understanding only.
 *
 * @author Fermata AI assistant
 */
public interface AiProvider extends NluEngine {

	@NonNull
	String getName();

	/** True when the provider is configured and may be tried right now. */
	boolean isAvailable();

	/** How long to wait for an answer before falling back to the offline engine. */
	default long timeoutMillis() {
		return 12_000L;
	}

	/**
	 * @param utterance what the user said or typed
	 * @param history   recent conversation turns (alternating user/assistant), may be empty
	 * @return a future with the understanding; the future must never be completed with a
	 * result whose intent is null - on failure the provider completes exceptionally
	 */
	FutureSupplier<NluResult> understand(@NonNull String utterance,
																			 @NonNull List<ConversationManager.Turn> history);

	/**
	 * Free-form conversation (not one of the whitelist commands). Only cloud providers
	 * implement this meaningfully; offline providers return a failed future.
	 */
	default FutureSupplier<String> chat(@NonNull String utterance,
																			@NonNull List<ConversationManager.Turn> history) {
		return me.aap.utils.async.Completed.failed(new UnsupportedOperationException());
	}
}
