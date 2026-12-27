package me.aap.fermata.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import androidx.annotation.NonNull;

import me.aap.utils.async.FutureSupplier;
import me.aap.utils.log.Log;

/**
 * Chooses the NLU engine for every request: the cloud provider when configured and online,
 * the offline rule engine otherwise, and the rule engine as the fallback whenever the cloud
 * provider fails, times out or answers nonsense. Also owns the free-form chat routing.
 *
 * @author Fermata AI assistant
 */
public class ProviderManager implements NluEngine {

	private final AtomicReference<AiProvider> cloud = new AtomicReference<>();
	private final RuleBasedNlu offline = new RuleBasedNlu();
	private final Listener listener;
	private volatile String lastUsed = "Offline rules";

	/** Observes provider switches - surfaced in the UI so failures are never silent. */
	public interface Listener {
		void onProviderChanged(@NonNull String name);

		/** The cloud provider failed and the offline engine took over. */
		default void onProviderError(@NonNull String message) {
		}
	}

	public ProviderManager(@NonNull Listener listener) {
		this.listener = listener;
	}

	public void setCloudProvider(AiProvider p) {
		cloud.set(p);
		listener.onProviderChanged(activeName());
	}

	public RuleBasedNlu getOfflineEngine() {
		return offline;
	}

	@NonNull
	public String activeName() {
		AiProvider p = cloud.get();
		return ((p != null) && p.isAvailable()) ? p.getName() : offline.getName();
	}

	/** The engine that actually produced the last understanding - truthful after fallbacks. */
	@NonNull
	public String lastUsedName() {
		return lastUsed;
	}

	public boolean isCloudActive() {
		AiProvider p = cloud.get();
		return (p != null) && p.isAvailable();
	}

	@Override
	public FutureSupplier<NluResult> understand(@NonNull String utterance,
																								@NonNull List<ConversationManager.Turn> history) {
		AiProvider p = cloud.get();
		if ((p != null) && p.isAvailable()) {
			return p.understand(utterance, history)
					.timeout(p.timeoutMillis())
					.then(
							r -> {
								if ((r.intent == NluResult.Intent.UNKNOWN) && !r.offline) {
									// The cloud did not recognize it - let the rule engine try once more
									lastUsed = offline.getName();
									listener.onProviderChanged(offline.getName());
									return offline.understand(utterance, history);
								}
								lastUsed = p.getName();
								listener.onProviderChanged(p.getName());
								return me.aap.utils.async.Completed.completed(r);
							},
							e -> {
								// Cloud failed or timed out: fall back to the offline engine
								Log.w("Cloud NLU failed, falling back to offline: ", e);
								String msg = e.getMessage();
								listener.onProviderError((e instanceof java.util.concurrent.TimeoutException) ?
										"the request timed out" :
										(msg != null) ? msg : e.getClass().getSimpleName());
								lastUsed = offline.getName();
								listener.onProviderChanged(offline.getName());
								return offline.understand(utterance, history);
							});
		}
		lastUsed = offline.getName();
		return offline.understand(utterance, history);
	}

	/**
	 * Free-form chat. Uses the cloud provider; offline returns a polite refusal as a normal
	 * result (never a fake success).
	 */
	public FutureSupplier<String> chat(@NonNull String utterance,
																		 @NonNull List<ConversationManager.Turn> history) {
		AiProvider p = cloud.get();
		if ((p != null) && p.isAvailable()) return p.chat(utterance, history);
		return me.aap.utils.async.Completed.completedNull();
	}

	@NonNull
	@Override
	public String getName() {
		return activeName();
	}

	/** The ordered engine chain, for diagnostics and tests. */
	@NonNull
	List<NluEngine> chain() {
		List<NluEngine> l = new ArrayList<>(2);
		AiProvider p = cloud.get();
		if ((p != null) && p.isAvailable()) l.add(p);
		l.add(offline);
		return l;
	}
}
