package me.aap.fermata.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import me.aap.fermata.media.lib.MediaLib;
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.log.Log;

/**
 * Validates and executes the whitelisted AI intents against the real application controls.
 * <p>
 * Security model: the intent enum is the whitelist; every slot is sanity-checked; nothing
 * outside of {@link AssistantControls} can be reached; failures produce honest spoken
 * explanations - the assistant never claims success for an action that did not happen.
 *
 * @author Fermata AI assistant
 */
public class CommandExecutor {

	/** The result of executing one command. */
	public static final class Outcome {
		public final boolean success;
		@NonNull
		public final String spoken;
		@Nullable
		public final List<MediaLib.PlayableItem> items; // results to display / pick from

		Outcome(boolean success, @NonNull String spoken, @Nullable List<MediaLib.PlayableItem> items) {
			this.success = success;
			this.spoken = spoken;
			this.items = items;
		}

		static Outcome ok(@NonNull String spoken) {
			return new Outcome(true, spoken, null);
		}

		static Outcome ok(@NonNull String spoken, @Nullable List<MediaLib.PlayableItem> items) {
			return new Outcome(true, spoken, items);
		}

		static Outcome fail(@NonNull String spoken) {
			return new Outcome(false, spoken, null);
		}
	}

	private final AssistantControls.PlaybackControl playback;
	private final AssistantControls.MediaSearchControl search;
	private final AssistantControls.AudioControl audio;
	private final AssistantControls.AppControl app;
	private final RecommendationEngine recommender;
	private final AiMemory memory;
	private final ConversationManager conversation;

	public CommandExecutor(@NonNull AssistantControls.PlaybackControl playback,
												 @NonNull AssistantControls.MediaSearchControl search,
												 @NonNull AssistantControls.AudioControl audio,
												 @NonNull AssistantControls.AppControl app,
												 @NonNull RecommendationEngine recommender,
												 @NonNull AiMemory memory,
												 @NonNull ConversationManager conversation) {
		this.playback = playback;
		this.search = search;
		this.audio = audio;
		this.app = app;
		this.recommender = recommender;
		this.memory = memory;
		this.conversation = conversation;
	}

	public FutureSupplier<Outcome> execute(@NonNull NluResult nlu) {
		try {
			return doExecute(nlu);
		} catch (Exception e) {
			Log.e(e, "Command execution failed");
			return Completed.completed(Outcome.fail("Something went wrong running that command."));
		}
	}

	private FutureSupplier<Outcome> doExecute(NluResult nlu) {
		switch (nlu.intent) {
			case PLAY:
				return play(nlu);
			case PAUSE:
				playback.pause();
				return done("Paused.");
			case RESUME:
				if (!playback.hasCurrentItem()) return resumeLast();
				playback.play();
				return done("Resumed.");
			case STOP:
				playback.stop();
				return done("Stopped.");
			case NEXT:
				playback.next();
				return done("Playing the next one.");
			case PREVIOUS:
				playback.previous();
				return done("Playing the previous one.");
			case SEEK:
				return seek(nlu, false);
			case SEEK_TO:
				return seek(nlu, true);
			case SPEED:
				return setSpeed(nlu);
			case SEARCH:
				return searchAndPresent(nlu, false);
			case OPEN_SECTION:
				return openSection(nlu);
			case RESUME_LAST:
				return resumeLast();
			case VOLUME:
				return volume(nlu);
			case EQUALIZER:
				return equalizer(nlu);
			case FAVORITES:
				return favorites(nlu);
			case IPTV_PROGRAMS:
				return iptvPrograms(nlu);
			case RECOMMEND:
				return recommend(nlu);
			case HISTORY:
				return history();
			case MEMORY_MANAGE:
				return memory(nlu);
			case APP_INFO:
			case HELP:
				return done(helpText());
			case CONFIRM:
				return confirm();
			case DENY:
				conversation.clearPending();
				return done("Okay, cancelled.");
			case CHAT:
				return chat(nlu);
			case UNKNOWN:
			default:
				return fail("I didn't catch that. You can ask me to play, pause, find or recommend something.");
		}
	}

	// ---- media ------------------------------------------------------------

	private FutureSupplier<Outcome> play(NluResult nlu) {
		String favAction = nlu.slot(NluResult.SLOT_FAV_ACTION);
		if ("play".equals(favAction)) return favorites(nlu);

		String query = nlu.slot(NluResult.SLOT_QUERY);
		if ((query == null) || query.isEmpty()) {
			if (playback.hasCurrentItem()) {
				playback.play();
				return done("Playing.");
			}
			return resumeLast();
		}
		return searchAndPresent(nlu, true);
	}

	private FutureSupplier<Outcome> searchAndPresent(NluResult nlu, boolean autoPlay) {
		String query = nlu.slotOr(NluResult.SLOT_QUERY, "");
		String ordinalSlot = nlu.slot(NluResult.SLOT_ORDINAL);
		if (!query.isEmpty()) memory.recordQuery(query);

		// An ordinal without a fresh query refers to the previous results
		if (query.isEmpty() && (ordinalSlot != null)) {
			return playFromLastResults(ordinalSlot);
		}

		FutureSupplier<List<MediaLib.PlayableItem>> f = query.isEmpty() ?
				recommender.recommendItems() : search.search(query);
		return f.map(items -> {
			items = filtered(items, nlu);
			if (items.isEmpty()) {
				return Outcome.fail("I couldn't find anything for " + describe(query) + ". " +
						"Nothing was played.");
			}
			conversation.setLastResults(new ArrayList<>(items));
			int idx = 0;
			if (ordinalSlot != null) {
				try {
					idx = Math.min(items.size(), Math.max(1, Integer.parseInt(ordinalSlot))) - 1;
				} catch (NumberFormatException ignore) {
				}
			}
			MediaLib.PlayableItem item = items.get(idx);
			playback.playItem(item);
			memory.recordPlay(search.getItemName(item), search.getItemArtist(item), null, null);

			StringBuilder sb = new StringBuilder("Found ").append(items.size()).append(" result");
			if (items.size() != 1) sb.append('s');
			sb.append(" for ").append(describe(query)).append(". Playing ")
					.append(nameOf(item)).append('.');
			if (items.size() > 1) {
				sb.append(" Say \"next\" or \"play the second one\" for another.");
			}
			return Outcome.ok(sb.toString(), items);
		});
	}

	private FutureSupplier<Outcome> playFromLastResults(String ordinalSlot) {
		List<Object> last = conversation.getLastResults();
		int idx;
		try {
			idx = Integer.parseInt(ordinalSlot) - 1;
		} catch (NumberFormatException e) {
			return Completed.completed(Outcome.fail("I'm not sure which one you mean."));
		}
		if ((idx < 0) || (idx >= last.size())) {
			return Completed.completed(Outcome.fail("That result is not on the list anymore."));
		}
		Object o = last.get(idx);
		if (o instanceof MediaLib.PlayableItem) {
			playback.playItem((MediaLib.PlayableItem) o);
			return Completed.completed(Outcome.ok("Playing " + nameOf((MediaLib.PlayableItem) o) + "."));
		}
		return Completed.completed(Outcome.fail("That result is not playable anymore."));
	}

	private static List<MediaLib.PlayableItem> filtered(List<MediaLib.PlayableItem> items, NluResult nlu) {
		String kind = nlu.slot(NluResult.SLOT_KIND);
		if ((kind == null) || items.isEmpty()) return items;
		switch (kind) {
			case "video":
				items = filter(items, MediaLib.PlayableItem::isVideo);
				break;
			case "music":
			case "song":
				items = filter(items, i -> !i.isVideo());
				break;
			default:
				break;
		}
		return items;
	}

	private static List<MediaLib.PlayableItem> filter(List<MediaLib.PlayableItem> items,
																										java.util.function.Predicate<MediaLib.PlayableItem> p) {
		List<MediaLib.PlayableItem> l = new ArrayList<>(items.size());
		for (MediaLib.PlayableItem i : items) if (p.test(i)) l.add(i);
		return l.isEmpty() ? items : l;
	}

	private FutureSupplier<Outcome> resumeLast() {
		return search.getLastPlayed().map(item -> {
			if (item == null) {
				return Outcome.fail("There is nothing to resume - I have no last played item.");
			}
			long pos = search.getLastPosition(item);
			playback.playItem(item);
			StringBuilder sb = new StringBuilder("Playing ").append(nameOf(item));
			if (pos > 0) sb.append(" where you left off.");
			else sb.append('.');
			return Outcome.ok(sb.toString());
		});
	}

	private FutureSupplier<Outcome> seek(NluResult nlu, boolean absolute) {
		String s = nlu.slot(NluResult.SLOT_SECONDS);
		if (s == null) return done("How far should I seek?");
		long v;
		try {
			v = Long.parseLong(s.trim());
		} catch (NumberFormatException e) {
			return done("I didn't understand the time.");
		}
		if (!playback.hasCurrentItem()) return fail("Nothing is playing right now.");
		if (!playback.isSeekable()) return fail("The current media cannot be seeked.");
		if (absolute) {
			if ((v < 0) || (v > 86_400)) return fail("That time is out of range.");
			if (!playback.seekTo(v)) return fail("Seeking failed.");
			return done("Jumped to " + formatTime(v) + ".");
		}
		if (v == 0) return done("Nothing to seek.");
		if (Math.abs(v) > 3600) return fail("That is too far.");
		if (!playback.seek((int) v)) return fail("Seeking failed.");
		return done(v > 0 ? "Skipped forward " + v + " seconds." : "Went back " + (-v) + " seconds.");
	}

	private FutureSupplier<Outcome> setSpeed(NluResult nlu) {
		String s = nlu.slot(NluResult.SLOT_SPEED);
		float speed;
		try {
			speed = Float.parseFloat(String.valueOf(s).replace(',', '.'));
		} catch (Exception e) {
			return done("What speed? For example 1.5.");
		}
		if ((speed < 0.25f) || (speed > 4f)) {
			return fail("Speed must be between 0.25 and 4.");
		}
		if (!playback.setSpeed(speed)) return fail("Playback speed is not supported right now.");
		return done("Speed set to " + String.format(Locale.US, "%.2f", speed) + "x.");
	}

	// ---- audio ------------------------------------------------------------

	private FutureSupplier<Outcome> volume(NluResult nlu) {
		String s = nlu.slotOr(NluResult.SLOT_VOLUME, "10");
		if (s.startsWith("abs:")) {
			// "set the volume to N": delta from the current level
			int target;
			try {
				target = Integer.parseInt(s.substring(4).trim());
			} catch (NumberFormatException e) {
				return done("What volume level?");
			}
			if ((target < 0) || (target > 100)) return fail("Volume must be between 0 and 100.");
			int cur = audio.getVolumePercent();
			if (cur < 0) return fail("Volume control is not available on this device.");
			int delta = target - cur;
			if (delta == 0) return done("Volume is already at " + target + " percent.");
			if (!audio.changeVolume(delta)) return fail("Volume control is not available on this device.");
			return done("Volume set to " + target + " percent.");
		}
		int delta;
		try {
			delta = Integer.parseInt(s.trim());
		} catch (NumberFormatException e) {
			return done("By how much should I change the volume?");
		}
		if (delta == 0) return done("Volume unchanged.");
		if (Math.abs(delta) > 100) return fail("Volume change out of range.");
		if (!audio.changeVolume(delta)) return fail("Volume control is not available on this device.");
		return done(delta > 0 ? "Volume up." : "Volume down.");
	}

	private FutureSupplier<Outcome> equalizer(NluResult nlu) {
		String target = nlu.slotOr(NluResult.SLOT_EQ_TARGET, "bass");
		int delta;
		try {
			delta = Integer.parseInt(nlu.slotOr(NluResult.SLOT_EQ_DELTA, "1"));
		} catch (NumberFormatException e) {
			delta = 1;
		}
		switch (target) {
			case "bass":
				if (!audio.hasEqualizer()) return fail("No audio effects are available right now.");
				return audio.changeBass(delta) ? done(bassText(delta)) : fail("Bass control failed.");
			case "treble":
				if (!audio.hasEqualizer()) return fail("No audio effects are available right now.");
				return audio.changeTreble(delta) ? done(trebleText(delta)) : fail("Treble control failed.");
			case "virtualizer":
				if (!audio.hasEqualizer()) return fail("No audio effects are available right now.");
				return audio.changeVirtualizer(delta) ? done(virtText(delta)) : fail("Virtualizer control failed.");
			default:
				return done("I can turn the bass, treble or virtualizer up or down.");
		}
	}

	private static String bassText(int delta) {
		return delta > 0 ? "Bass boosted." : "Bass reduced.";
	}

	private static String trebleText(int delta) {
		return delta > 0 ? "Treble up." : "Treble down.";
	}

	private static String virtText(int delta) {
		return delta > 0 ? "Virtualizer stronger." : "Virtualizer weaker.";
	}

	// ---- favorites, tv, sections -------------------------------------------

	private FutureSupplier<Outcome> favorites(NluResult nlu) {
		String action = nlu.slotOr(NluResult.SLOT_FAV_ACTION, "play");
		switch (action) {
			case "play":
				return search.getFavorites().map(favs -> {
					if (favs.isEmpty()) return Outcome.fail("Your favorites list is empty.");
					MediaLib.PlayableItem item = favs.get(0);
					playback.playItem(item);
					String extra = (favs.size() > 1) ? " " + favs.size() + " favorites found, starting with " +
							nameOf(item) + "." : " Playing " + nameOf(item) + ".";
					return Outcome.ok("Playing your favorites." + extra, favs);
				});
			case "show":
				if (app.showSection("favorites")) return done("Here are your favorites.");
				return fail("The favorites section is not available right now.");
			case "add":
			case "remove":
				MediaLib.PlayableItem cur = currentItem();
				if (cur == null) return fail("Nothing is playing right now, so there is nothing to " + action + ".");
				search.toggleFavorite(cur, action.equals("add"));
				return done(action.equals("add") ?
						nameOf(cur) + " added to favorites." : nameOf(cur) + " removed from favorites.");
			default:
				return done("I can play, show your favorites, or add and remove the current item.");
		}
	}

	private FutureSupplier<Outcome> iptvPrograms(NluResult nlu) {
		if (!search.hasTv()) {
			return fail("The IPTV addon is not installed, so I cannot show TV programs.");
		}
		String query = nlu.slotOr(NluResult.SLOT_QUERY, "");
		if (!query.isEmpty()) {
			return search.getTvChannels().map(channels -> {
				List<MediaLib.PlayableItem> found = new ArrayList<>();
				String q = query.toLowerCase(Locale.ROOT);
				for (MediaLib.PlayableItem c : channels) {
					String name = search.getItemName(c);
					if ((name != null) && name.toLowerCase(Locale.ROOT).contains(q)) found.add(c);
				}
				if (found.isEmpty()) return Outcome.fail("No TV channel matches " + describe(query) + ".");
				conversation.setLastResults(new ArrayList<>(found));
				playback.playItem(found.get(0));
				return Outcome.ok("Playing channel " + nameOf(found.get(0)) + ". " +
						(found.size() > 1 ? found.size() + " channels match." : ""), found);
			});
		}
		if (app.showSection("tv")) return done("Here are the TV channels.");
		return fail("The TV section is not available right now.");
	}

	private FutureSupplier<Outcome> openSection(NluResult nlu) {
		String section = nlu.slotOr(NluResult.SLOT_SECTION, "");
		if (app.showSection(section)) return done("Opened " + section + ".");
		return fail("The " + section + " section is not available right now.");
	}

	// ---- recommendations, memory, misc --------------------------------------

	private FutureSupplier<Outcome> recommend(NluResult nlu) {
		String subject = nlu.slotOr(NluResult.SLOT_SUBJECT, "");
		return recommender.recommend(nlu.slotOr(NluResult.SLOT_KIND, ""), subject).map(recs -> {
			if (recs.isEmpty()) {
				return Outcome.fail("I have nothing to recommend yet. Play something and I will learn " +
						"what you like.");
			}
			List<MediaLib.PlayableItem> items = new ArrayList<>(recs.size());
			StringBuilder sb = new StringBuilder("Here is what I can suggest:");
			for (int i = 0; i < recs.size(); i++) {
				RecommendationEngine.Recommendation r = recs.get(i);
				items.add(r.item);
				sb.append(' ').append(i + 1).append(". ").append(nameOf(r.item)).append(" - ").append(r.reason).append('.');
			}
			conversation.setLastResults(items);
			return Outcome.ok(sb.toString(), items);
		});
	}

	private FutureSupplier<Outcome> history() {
		List<AiMemory.HistoryItem> h = memory.getHistory(5);
		if (h.isEmpty()) return done("I have no playback history yet.");
		StringBuilder sb = new StringBuilder("Recently you asked me to:");
		for (AiMemory.HistoryItem hi : h) sb.append(' ').append(hi.text).append(',');
		sb.setLength(sb.length() - 1);
		sb.append('.');
		return done(sb.toString());
	}

	private FutureSupplier<Outcome> memory(NluResult nlu) {
		String action = nlu.slotOr(NluResult.SLOT_MEMORY_ACTION, "show");
		switch (action) {
			case "show": {
				List<AiMemory.Entry> all = memory.all();
				if (all.isEmpty()) return done("I haven't learned anything about you yet.");
				StringBuilder sb = new StringBuilder("I remember: ");
				for (int i = 0; i < Math.min(5, all.size()); i++) {
					sb.append(all.get(i).display).append(", ");
				}
				sb.setLength(sb.length() - 2);
				sb.append(". You can delete any of it in the assistant memory settings.");
				return done(sb.toString());
			}
			case "clear":
				memory.clear(true);
				return done("All my memory about you is erased.");
			case "forget": {
				String subject = nlu.slotOr(NluResult.SLOT_SUBJECT, "");
				if (subject.isEmpty()) return done("What should I forget?");
				return memory.forget(subject) ? done("Forgot about " + subject + ".") :
						done("I don't have anything about " + subject + " in my memory.");
			}
			default:
				return done("I can show, forget or clear my memory.");
		}
	}

	private FutureSupplier<Outcome> confirm() {
		ConversationManager.PendingQuestion q = conversation.getPending();
		if (q == null) return done("Okay.");
		conversation.clearPending();
		return resumeLast();
	}

	private FutureSupplier<Outcome> chat(NluResult nlu) {
		// Cloud conversational reply slot (from the provider) or a live chat call
		String reply = nlu.slot(NluResult.SLOT_REPLY);
		if (reply != null) return done(reply);
		return Completed.completed(Outcome.fail(
				"Free-form questions need a cloud provider. Configure one in the AI settings, " +
						"or ask me to play, find or recommend media - that works offline."));
	}

	// ---- helpers ------------------------------------------------------------

	@Nullable
	private MediaLib.PlayableItem currentItem() {
		return (playback instanceof FermataControllers.FermataPlayback) ?
				((FermataControllers.FermataPlayback) playback).getCurrentPlayableItem() : null;
	}

	private static String describe(String query) {
		return ((query == null) || query.isEmpty()) ? "that" : "\"" + query + "\"";
	}

	private String nameOf(MediaLib.Item item) {
		String n = search.getItemName(item);
		return (n == null) ? "the item" : n;
	}

	private static String formatTime(long sec) {
		long h = sec / 3600, m = (sec % 3600) / 60, s = sec % 60;
		if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
		return String.format(Locale.US, "%d:%02d", m, s);
	}

	private static FutureSupplier<Outcome> done(String text) {
		return Completed.completed(Outcome.ok(text));
	}

	private static FutureSupplier<Outcome> fail(String text) {
		return Completed.completed(Outcome.fail(text));
	}

	@NonNull
	private static String helpText() {
		return "I can play, pause, resume and stop; skip and seek; change speed and volume; " +
				"turn the bass up or down; find and play media, favorites and TV channels; " +
				"recommend something; resume where you left off; and remember what you like. " +
				"Just ask in plain words.";
	}
}
