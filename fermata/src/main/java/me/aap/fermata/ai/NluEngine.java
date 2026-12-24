package me.aap.fermata.ai;

import java.util.List;

import androidx.annotation.NonNull;

import me.aap.utils.async.FutureSupplier;

/**
 * Natural Language Understanding - turns a plain-language utterance into an {@link NluResult}.
 * Implementations must be thread-safe and must never block the caller thread.
 *
 * @author Fermata AI assistant
 */
public interface NluEngine {

	/**
	 * @param utterance what the user said or typed
	 * @param history   the recent conversation turns, for context resolution (may be empty)
	 * @return a future completed with the understanding result
	 */
	FutureSupplier<NluResult> understand(@NonNull String utterance,
																			 @NonNull List<ConversationManager.Turn> history);

	/** Human-readable engine name, shown in the assistant UI. */
	@NonNull
	String getName();
}
