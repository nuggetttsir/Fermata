package me.aap.fermata.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import androidx.annotation.NonNull;

import me.aap.fermata.media.lib.MediaLib;
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.log.Log;

/**
 * Explainable recommendations built strictly from content that really exists in the user's
 * media library and the user's own remembered preferences. The engine never invents titles
 * and never recommends network content when the device is offline.
 *
 * @author Fermata AI assistant
 */
public class RecommendationEngine {

	/** One recommendation: a real playable item, a reason and the computed score. */
	public static final class Recommendation {
		public final MediaLib.PlayableItem item;
		public final String reason;
		public final double score;

		Recommendation(MediaLib.PlayableItem item, String reason, double score) {
			this.item = item;
			this.reason = reason;
			this.score = score;
		}
	}

	private final AssistantControls.MediaSearchControl search;
	private final AiMemory memory;
	private final ContextManager context;
	/** Title of the currently playing item (to exclude it), or null. */
	private final Supplier<String> currentTitle;

	public RecommendationEngine(@NonNull AssistantControls.MediaSearchControl search,
															@NonNull AiMemory memory,
															@NonNull ContextManager context,
															@NonNull Supplier<String> currentTitle) {
		this.search = search;
		this.memory = memory;
		this.context = context;
		this.currentTitle = currentTitle;
	}

	/** Recommendations as playable items only. */
	@NonNull
	public FutureSupplier<List<MediaLib.PlayableItem>> recommendItems() {
		return recommend("", "").map(recs -> {
			List<MediaLib.PlayableItem> l = new ArrayList<>(recs.size());
			for (Recommendation r : recs) l.add(r.item);
			return l;
		});
	}

	/**
	 * @param kind    optional content kind slot (music, podcast, channel...)
	 * @param subject optional free-text subject ("something relaxing")
	 */
	@NonNull
	public FutureSupplier<List<Recommendation>> recommend(@NonNull String kind,
																												@NonNull String subject) {
		ContextManager.ContextInfo ctx = context.snapshot();
		// Offline: only local media may be recommended. Online: favorites are the strongest base.
		FutureSupplier<List<MediaLib.PlayableItem>> base =
				ctx.online ? search.getFavorites() : search.getLocalMedia();
		return base.then(b -> {
			if ((b == null) || b.isEmpty()) b = search.getLocalMedia().get();
			return Completed.completed(rank(b, subject, ctx));
		});
	}

	@NonNull
	private List<Recommendation> rank(@NonNull List<MediaLib.PlayableItem> base,
																		@NonNull String subject,
																		@NonNull ContextManager.ContextInfo ctx) {
		List<AiMemory.Entry> prefs = memory.topContent(10);
		List<Recommendation> out = new ArrayList<>();
		int wantMinutes = ctx.listeningMinutes();
		boolean shortSession = (wantMinutes > 0) && (wantMinutes <= 15);
		boolean longSession = (wantMinutes >= 60);
		String cur = currentTitle.get();
		String subj = subject.toLowerCase(Locale.ROOT).trim();

		for (MediaLib.PlayableItem item : base) {
			String name = search.getItemName(item);
			if ((name != null) && name.equals(cur)) continue; // never recommend what is playing now

			String artist = search.getItemArtist(item);
			long pos = search.getLastPosition(item);
			long dur = duration(item);

			double score = 0;
			StringBuilder reason = new StringBuilder();

			// Interrupted content: "resume where you left off"
			if ((pos > 30_000) && (dur > 0) && (pos < dur - 30_000)) {
				score += 3;
				reason.append("you stopped here last time");
			}

			String hay = ((name != null ? name : "") + " " + (artist != null ? artist : ""))
					.toLowerCase(Locale.ROOT);
			boolean matched = false;

			for (AiMemory.Entry e : prefs) {
				if ((e.kind == AiMemory.Kind.ARTIST) && (artist != null) && !artist.isBlank() &&
						hay.contains(artist.toLowerCase(Locale.ROOT))) {
					score += e.score() * 4;
					matched = true;
					if (reason.length() == 0) reason.append("you often listen to ").append(e.display);
				} else if ((e.kind == AiMemory.Kind.GENRE || e.kind == AiMemory.Kind.SUBJECT) &&
						!subj.isEmpty() && hay.contains(subj)) {
					score += e.score() * 3;
					matched = true;
					if (reason.length() == 0) reason.append("it matches what you asked for");
				} else if ((e.kind == AiMemory.Kind.TRACK) && (name != null) && hay.contains(e.key)) {
					score += e.score() * 2;
					matched = true;
					if (reason.length() == 0) reason.append("you played this before");
				}
				// Rejected content must not keep coming back
				if ((e.kind == AiMemory.Kind.TRACK) && (name != null) &&
						hay.contains(e.key) && (e.rejected > 0)) {
					score -= e.rejected * 2;
				}
			}

			// Context fit: content length vs. the declared session length
			if ((dur > 0) && (wantMinutes > 0)) {
				long minutes = dur / 60_000;
				if (shortSession && (minutes <= wantMinutes)) {
					score += 1.5;
					if (reason.length() == 0) reason.append("it fits your short session");
				} else if (longSession && (minutes >= 30)) {
					score += 1.5;
					if (reason.length() == 0) reason.append("good for a long drive");
				} else if (!shortSession && !longSession && (minutes > wantMinutes * 2)) {
					score -= 1;
				}
			}

			// Skip clearly negative candidates unless nothing better exists
			if (score < 0) continue;

			if (!matched && (reason.length() == 0)) {
				reason.append(ctx.online ? "from your media" : "available offline");
			}
			out.add(new Recommendation(item, reason.toString(), score));
			if (out.size() >= 12) break;
		}

		out.sort((a, b) -> Double.compare(b.score, a.score));
		if (out.size() > 5) out.subList(5, out.size()).clear();
		return out;
	}

	/** Cached duration, or -1 when unknown. Never blocks for long: durations are cached by the lib. */
	private static long duration(MediaLib.PlayableItem item) {
		try {
			FutureSupplier<Long> f = item.getDuration();
			if (f.isDone() && !f.isFailed()) {
				Long d = f.get();
				return (d != null) ? d : -1;
			}
		} catch (Exception e) {
			Log.d("Duration unavailable: ", e);
		}
		return -1;
	}
}
