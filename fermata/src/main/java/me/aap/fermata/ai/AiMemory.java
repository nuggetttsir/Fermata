package me.aap.fermata.ai;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;

/**
 * Local, private memory of the assistant: what the user plays, likes and asks for.
 * <p>
 * Everything stays in the application's own private preferences - nothing is sent anywhere by
 * this class. The user can list, delete individual entries, disable learning and clear all of it
 * (see {@link #forget(String)}, {@link #setLearningEnabled(boolean)}, {@link #clear()}).
 * The serialization is a plain-text format (URL-encoded fields separated by '|'), so the memory
 * is testable on the JVM without Android or JSON dependencies.
 *
 * @author Fermata AI assistant
 */
public class AiMemory implements AssistantPrefs {

	/** What kind of preference is remembered. */
	public enum Kind {
		ARTIST, GENRE, CHANNEL, PLAYLIST, TRACK, SUBJECT;

		@NonNull
		public static Kind of(String name) {
			try {
				return valueOf(name.toUpperCase(Locale.ROOT));
			} catch (Exception e) {
				return SUBJECT;
			}
		}
	}

	/** One remembered preference with a confidence score. */
	public static final class Entry {
		public final Kind kind;
		public final String key;      // normalized, lower case
		public final String display;  // as shown to the user
		public float confidence;      // 0..1
		public int uses;
		public int rejected;
		public long lastUsed;

		Entry(Kind kind, String key, String display, float confidence, int uses, int rejected, long lastUsed) {
			this.kind = kind;
			this.key = key;
			this.display = display;
			this.confidence = confidence;
			this.uses = uses;
			this.rejected = rejected;
			this.lastUsed = lastUsed;
		}

		/** Confidence minus the rejection penalty - used for ranking. */
		public float score() {
			return Math.max(0f, confidence - (rejected * 0.15f));
		}

		@Override
		@NonNull
		public String toString() {
			return display + " (" + kind.name().toLowerCase(Locale.ROOT) + ", " +
					Math.round(confidence * 100) + "%)";
		}
	}

	/** One interaction-history record. */
	public static final class HistoryItem {
		public final long time;
		public final String type;  // play|search|command|recommend
		public final String text;

		HistoryItem(long time, String type, String text) {
			this.time = time;
			this.type = type;
			this.text = text;
		}
	}

	private static final int MAX_ENTRIES = 200;
	private static final int MAX_HISTORY = 100;
	private static final float CONF_STEP = 0.2f;
	private static final char SEP = '|';

	private final PreferenceStore store;
	private List<Entry> entries;
	private List<HistoryItem> history;

	public AiMemory(@NonNull PreferenceStore store) {
		this.store = store;
	}

	public boolean isLearningEnabled() {
		return store.getBooleanPref(LEARNING_ENABLED);
	}

	public void setLearningEnabled(boolean enabled) {
		store.applyBooleanPref(LEARNING_ENABLED, enabled);
	}

	/** The user played something - strengthen the corresponding preferences. */
	public synchronized void recordPlay(@NonNull String display, @Nullable String artist,
																				@Nullable String genre, @Nullable Kind channelKind) {
		if (!isLearningEnabled()) return;
		long now = System.currentTimeMillis();
		if ((artist != null) && !artist.isBlank()) upsert(Kind.ARTIST, artist, now);
		if ((genre != null) && !genre.isBlank()) upsert(Kind.GENRE, genre, now);
		if (channelKind != null) upsert(channelKind, display, now);
		else if ((display != null) && !display.isBlank()) upsert(Kind.TRACK, display, now);
		addHistory("play", display);
	}

	/** The user asked for something (search, recommendation) - remember the subject. */
	public synchronized void recordQuery(@NonNull String query) {
		if (!isLearningEnabled()) return;
		addHistory("search", query);
		if ((query.length() > 2) && (query.length() < 60)) {
			upsert(Kind.SUBJECT, query, System.currentTimeMillis());
		}
	}

	/** The user rejected (skipped / declined) something recommended. */
	public synchronized void recordRejection(@NonNull String display) {
		if (!isLearningEnabled()) return;
		String key = norm(display);
		for (Entry e : loadEntries()) {
			if (e.key.equals(key)) {
				e.rejected++;
				e.lastUsed = System.currentTimeMillis();
				saveEntries();
				return;
			}
		}
	}

	public synchronized void addHistory(@NonNull String type, @NonNull String text) {
		List<HistoryItem> h = loadHistory();
		h.add(0, new HistoryItem(System.currentTimeMillis(), type, text));
		while (h.size() > MAX_HISTORY) h.remove(h.size() - 1);
		store.applyStringPref(INTERACTION_JSON, serializeHistory(h));
		history = h;
	}

	@NonNull
	public synchronized List<HistoryItem> getHistory(int limit) {
		List<HistoryItem> h = loadHistory();
		return h.subList(0, Math.min(limit, h.size()));
	}

	@NonNull
	public synchronized List<Entry> all() {
		List<Entry> l = new ArrayList<>(loadEntries());
		l.sort(Comparator.comparingDouble(Entry::score).reversed());
		return l;
	}

	@NonNull
	public synchronized List<Entry> top(@Nullable Kind kind, int n) {
		List<Entry> l = new ArrayList<>();
		for (Entry e : loadEntries()) {
			if ((kind == null) || (e.kind == kind)) l.add(e);
		}
		l.sort(Comparator.comparingDouble(Entry::score).reversed());
		return l.subList(0, Math.min(n, l.size()));
	}

	/** Top preferences of the kinds that matter for content recommendations. */
	@NonNull
	public synchronized List<Entry> topContent(int n) {
		List<Entry> l = new ArrayList<>();
		for (Entry e : loadEntries()) {
			if (e.kind != Kind.SUBJECT) l.add(e);
		}
		l.sort(Comparator.comparingDouble(Entry::score).reversed());
		return l.subList(0, Math.min(n, l.size()));
	}

	/** Best matching entry for a free-form subject, or null. */
	@Nullable
	public synchronized Entry match(@NonNull String subject) {
		String k = norm(subject);
		if (k.isEmpty()) return null;
		Entry best = null;
		for (Entry e : loadEntries()) {
			if (e.key.equals(k) || e.key.contains(k) || k.contains(e.key)) {
				if ((best == null) || (e.score() > best.score())) best = e;
			}
		}
		return best;
	}

	/** Deletes the entry with the given key or display name. @return true when something was deleted. */
	public synchronized boolean forget(@NonNull String keyOrDisplay) {
		String k = norm(keyOrDisplay);
		List<Entry> l = loadEntries();
		boolean removed = l.removeIf(e -> e.key.equals(k) || norm(e.display).equals(k));
		if (removed) {
			store.applyStringPref(MEMORY_JSON, serialize(l));
			entries = l;
		}
		return removed;
	}

	/** Clears all learned preferences (the interaction history too, when {@code withHistory}). */
	public synchronized void clear(boolean withHistory) {
		store.applyStringPref(MEMORY_JSON, "{}");
		entries = new ArrayList<>(0);
		if (withHistory) {
			store.applyStringPref(INTERACTION_JSON, "[]");
			history = new ArrayList<>(0);
		}
	}

	public synchronized int size() {
		return loadEntries().size();
	}

	private void upsert(Kind kind, String display, long now) {
		String key = norm(display);
		if (key.isEmpty()) return;
		List<Entry> l = loadEntries();
		for (Entry e : l) {
			if (e.key.equals(key) && (e.kind == kind)) {
				e.confidence = Math.min(0.99f, e.confidence + ((1f - e.confidence) * CONF_STEP));
				e.uses++;
				e.lastUsed = now;
				saveEntries();
				return;
			}
		}
		if (l.size() >= MAX_ENTRIES) {
			// drop the weakest
			Entry weakest = null;
			for (Entry e : l) if ((weakest == null) || (e.score() < weakest.score())) weakest = e;
			if (weakest != null) l.remove(weakest);
		}
		l.add(new Entry(kind, key, display.trim(), CONF_STEP, 1, 0, now));
		saveEntries();
	}

	private String norm(String s) {
		return RuleBasedNlu.clean(s);
	}

	@NonNull
	private List<Entry> loadEntries() {
		if (entries != null) return entries;
		return entries = deserialize(store.getStringPref(MEMORY_JSON));
	}

	private void saveEntries() {
		store.applyStringPref(MEMORY_JSON, serialize(entries));
	}

	@NonNull
	private List<HistoryItem> loadHistory() {
		if (history != null) return history;
		return history = deserializeHistory(store.getStringPref(INTERACTION_JSON));
	}

	@NonNull
	static List<Entry> deserialize(@Nullable String data) {
		List<Entry> l = new ArrayList<>();
		if ((data == null) || data.isBlank() || "{}".equals(data.trim())) return l;
		String[] records = data.split("\n");
		for (String r : records) {
			String[] f = r.split("\\" + SEP, -1);
			if (f.length < 7) continue;
			try {
				l.add(new Entry(Kind.of(dec(f[0])), dec(f[1]), dec(f[2]),
						Float.parseFloat(f[3]), Integer.parseInt(f[4]), Integer.parseInt(f[5]),
						Long.parseLong(f[6])));
			} catch (Exception ignore) {
			}
		}
		return l;
	}

	@NonNull
	static String serialize(@NonNull List<Entry> l) {
		if (l.isEmpty()) return "{}";
		StringBuilder b = new StringBuilder(l.size() * 48);
		for (Entry e : l) {
			b.append(enc(e.kind.name())).append(SEP).append(enc(e.key)).append(SEP)
					.append(enc(e.display)).append(SEP).append(e.confidence).append(SEP)
					.append(e.uses).append(SEP).append(e.rejected).append(SEP).append(e.lastUsed).append('\n');
		}
		b.setLength(b.length() - 1);
		return b.toString();
	}

	@NonNull
	static List<HistoryItem> deserializeHistory(@Nullable String data) {
		List<HistoryItem> l = new ArrayList<>();
		if ((data == null) || data.isBlank() || "[]".equals(data.trim())) return l;
		for (String r : data.split("\n")) {
			String[] f = r.split("\\" + SEP, -1);
			if (f.length < 3) continue;
			try {
				l.add(new HistoryItem(Long.parseLong(f[0]), dec(f[1]), dec(f[2])));
			} catch (Exception ignore) {
			}
		}
		return l;
	}

	@NonNull
	static String serializeHistory(@NonNull List<HistoryItem> l) {
		if (l.isEmpty()) return "[]";
		StringBuilder b = new StringBuilder(l.size() * 32);
		for (HistoryItem h : l) {
			b.append(h.time).append(SEP).append(enc(h.type)).append(SEP).append(enc(h.text)).append('\n');
		}
		b.setLength(b.length() - 1);
		return b.toString();
	}

	private static String enc(String s) {
		try {
			return URLEncoder.encode(s, "UTF-8");
		} catch (UnsupportedEncodingException e) {
			return s;
		}
	}

	private static String dec(String s) {
		try {
			return URLDecoder.decode(s, "UTF-8");
		} catch (UnsupportedEncodingException | IllegalArgumentException e) {
			return s;
		}
	}

	/** Sorts the given entries by score (highest first). */
	static void sortByScore(List<Entry> l) {
		Collections.sort(l, (a, b1) -> Float.compare(b1.score(), a.score()));
	}
}
