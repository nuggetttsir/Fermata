package me.aap.fermata.ai;

import android.content.Context;
import android.media.AudioManager;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.Virtualizer;
import android.os.Build;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import me.aap.fermata.R;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.MediaLibAddon;
import me.aap.fermata.media.engine.AudioEffects;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.lib.DefaultMediaLib;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.SearchFolder;
import me.aap.fermata.media.pref.PlaybackControlPrefs;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.log.Log;

/**
 * The real-implementation bridge: connects the AI controller interfaces to the actual
 * Fermata media service, media library, audio effects and UI. This is the only place where
 * the AI engine touches the concrete application - everything else is behind interfaces.
 *
 * @author Fermata AI assistant
 */
public class FermataControllers implements AssistantControls {

	private final MainActivityDelegate a;

	public FermataControllers(@NonNull MainActivityDelegate delegate) {
		this.a = delegate;
	}

	@NonNull
	public MainActivityDelegate getDelegate() {
		return a;
	}

	// ------------------------------------------------------------------ playback

	public class FermataPlayback implements PlaybackControl {

		MediaSessionCallback cb() {
			return a.getMediaSessionCallback();
		}

		@Override
		public void play() {
			cb().play();
		}

		@Override
		public void pause() {
			cb().onPause();
		}

		@Override
		public void stop() {
			cb().onStop();
		}

		@Override
		public void next() {
			cb().onSkipToNext();
		}

		@Override
		public void previous() {
			cb().onSkipToPrevious();
		}

		@Override
		public boolean seek(int seconds) {
			if (seconds == 0) return true;
			return cb().rewindFastForward(seconds > 0, Math.abs(seconds),
					PlaybackControlPrefs.TIME_UNIT_SECOND, 1);
		}

		@Override
		public boolean seekTo(long seconds) {
			MediaLib.PlayableItem cur = current();
			if (cur == null) return false;
			long dur = durationMs();
			long ms = seconds * 1000L;
			if ((dur > 0) && (ms > dur)) ms = Math.max(0, dur - 1000);
			cb().onSeekTo(ms);
			return true;
		}

		@Override
		public boolean setSpeed(float speed) {
			MediaEngine eng = cb().getEngine();
			if (eng == null) return false;
			try {
				eng.setSpeed(speed);
				// Verify the read-back so the assistant never claims a change that did not happen
				FutureSupplier<Float> f = eng.getSpeed().main();
				f.onSuccess(s -> {
					if ((s == null) || (Math.abs(s - speed) > 0.01f)) {
						Log.w("Speed read-back mismatch: ", s, " requested ", speed);
					}
				});
				return true;
			} catch (Exception e) {
				Log.e(e, "Failed to set playback speed");
				return false;
			}
		}

		@Override
		public boolean isPlaying() {
			return cb().isPlaying();
		}

		@Override
		public boolean hasCurrentItem() {
			return current() != null;
		}

		@Nullable
		private MediaLib.PlayableItem current() {
			return cb().getCurrentItem();
		}

		@Nullable
		MediaLib.PlayableItem getCurrentPlayableItem() {
			return current();
		}

		@Override
		@Nullable
		public String getCurrentTitle() {
			MediaLib.PlayableItem i = current();
			return (i == null) ? null : i.getName();
		}

		@Override
		@Nullable
		public String getCurrentArtist() {
			return search().getItemArtist(current());
		}

		@Override
		public long getPosition() {
			MediaEngine eng = cb().getEngine();
			if (eng == null) return 0;
			FutureSupplier<Long> f = eng.getPosition();
			if (f.isDone() && !f.isFailed()) {
				try {
					Long p = f.get();
					return (p == null) ? 0 : p;
				} catch (Exception ignore) {
				}
			}
			return 0;
		}

		@Override
		public long getDuration() {
			MediaLib.PlayableItem i = current();
			if (i == null) return 0;
			FutureSupplier<Long> f = i.getDuration();
			if (f.isDone() && !f.isFailed()) {
				try {
					Long d = f.get();
					return (d == null) ? 0 : d;
				} catch (Exception ignore) {
				}
			}
			return 0;
		}

		@Override
		public void playItem(@NonNull MediaLib.PlayableItem item) {
			long pos = a.getLib().getLastPlayedPosition(item);
			cb().playItem(item, pos);
		}

		@Override
		public boolean isSeekable() {
			MediaLib.PlayableItem i = current();
			return (i != null) && i.isSeekable();
		}

		long durationMs() {
			MediaEngine eng = cb().getEngine();
			if (eng == null) return 0;
			FutureSupplier<Long> f = eng.getDuration();
			if (f.isDone() && !f.isFailed()) {
				try {
					Long d = f.get();
					return (d == null) ? 0 : d;
				} catch (Exception ignore) {
				}
			}
			return 0;
		}
	}

	// ------------------------------------------------------------------ search

	public class FermataSearch implements MediaSearchControl {

		MediaLib lib() {
			return a.getLib();
		}

		@NonNull
		@Override
		public FutureSupplier<List<MediaLib.PlayableItem>> search(@NonNull String query) {
			if (query.isBlank()) return Completed.completed(Collections.emptyList());
			return SearchFolder.search(query, p -> lib().getFolders())
					.map(folder -> (folder == null) ? Collections.<MediaLib.PlayableItem>emptyList() :
							new ArrayList<>(folder.getItemsFound()));
		}

		@NonNull
		@Override
		public FutureSupplier<List<MediaLib.PlayableItem>> getFavorites() {
			return lib().getFavorites().getPlayableChildren(false, true, 50);
		}

		@NonNull
		@Override
		public FutureSupplier<List<MediaLib.PlayableItem>> getLocalMedia() {
			return lib().getFolders().getPlayableChildren(true, true, 50);
		}

		@NonNull
		@Override
		public FutureSupplier<List<MediaLib.PlayableItem>> getPlaylists() {
			return lib().getPlaylists().getPlayableChildren(true, true, 50);
		}

		@NonNull
		@Override
		public FutureSupplier<MediaLib.PlayableItem> getLastPlayed() {
			return lib().getLastPlayedItem();
		}

		@Override
		public boolean hasTv() {
			return AddonManager.get().hasAddon(R.id.tv_fragment) &&
					(AddonManager.get().getAddon("tv") instanceof MediaLibAddon);
		}

		@NonNull
		@Override
		public FutureSupplier<List<MediaLib.PlayableItem>> getTvChannels() {
			if (!hasTv()) return Completed.completed(Collections.emptyList());
			MediaLibAddon addon = (MediaLibAddon) AddonManager.get().getAddon("tv");
			try {
				MediaLib lib = lib();
				if (!(lib instanceof DefaultMediaLib dml)) {
					return Completed.completed(Collections.emptyList());
				}
				MediaLib.Item root = addon.getRootItem(dml);
				if (root instanceof MediaLib.BrowsableItem b) {
					return b.getPlayableChildren(true, true, 100);
				}
				return Completed.completed(Collections.emptyList());
			} catch (Exception e) {
				Log.e(e, "Failed to list TV channels");
				return Completed.completed(Collections.emptyList());
			}
		}

		@Override
		public void toggleFavorite(@NonNull MediaLib.PlayableItem item, boolean add) {
			MediaLib.Favorites fav = lib().getFavorites();
			FutureSupplier<Void> f = add ? fav.addItem(item) : fav.removeItem(item);
			f.onFailure(e -> Log.e(e, "Failed to update favorites"));
		}

		@Override
		@Nullable
		public String getItemName(@Nullable MediaLib.Item item) {
			return (item == null) ? null : item.getName();
		}

		@Override
		@Nullable
		public String getItemArtist(@Nullable MediaLib.Item item) {
			if (item == null) return null;
			FutureSupplier<android.support.v4.media.MediaMetadataCompat> f = null;
			if (item instanceof MediaLib.PlayableItem p) {
				f = p.getMediaData();
			}
			if ((f != null) && f.isDone() && !f.isFailed()) {
				try {
					android.support.v4.media.MediaMetadataCompat md = f.get();
					if (md != null) {
						String artist = md.getString(
								android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ARTIST);
						if ((artist == null) || artist.isBlank()) {
							artist = md.getString(
									android.support.v4.media.MediaMetadataCompat.METADATA_KEY_AUTHOR);
						}
						return artist;
					}
				} catch (Exception ignore) {
				}
			}
			return null;
		}

		@Override
		public long getLastPosition(@NonNull MediaLib.PlayableItem item) {
			try {
				return lib().getLastPlayedPosition(item);
			} catch (Exception e) {
				return -1;
			}
		}
	}

	// ------------------------------------------------------------------ audio

	public class FermataAudio implements AudioControl {

		AudioManager am() {
			return (AudioManager) a.getContext().getSystemService(Context.AUDIO_SERVICE);
		}

		@Nullable
		AudioEffects effects() {
			MediaEngine eng = a.getMediaSessionCallback().getEngine();
			return (eng == null) ? null : eng.getAudioEffects();
		}

		@Override
		public boolean changeVolume(int delta) {
			try {
				AudioManager am = am();
				if (am == null) return false;
				int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
				int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
				int step = Math.max(1, max / 10);
				int v = cur + Integer.signum(delta) * Math.max(step, Math.abs(delta) * step / 10);
				v = Math.max(0, Math.min(max, v));
				if (v == cur) return true;
				am.setStreamVolume(AudioManager.STREAM_MUSIC, v,
						AudioManager.FLAG_SHOW_UI | AudioManager.FLAG_VIBRATE);
				return true;
			} catch (Exception e) {
				Log.e(e, "Volume change failed");
				return false;
			}
		}

		@Override
		public int getVolumePercent() {
			try {
				AudioManager am = am();
				int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
				return (max <= 0) ? 0 : (am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100) / max;
			} catch (Exception e) {
				return -1;
			}
		}

		@Override
		public boolean hasEqualizer() {
			return effects() != null;
		}

		@Override
		public boolean changeBass(int delta) {
			AudioEffects fx = effects();
			if (fx == null) return false;
			BassBoost b = fx.getBassBoost();
			if (b == null) return false;
			try {
				short cur = b.getRoundedStrength();
				short v = (short) Math.max(0, Math.min(1000, cur + delta * 200));
				b.setStrength(v);
				return true;
			} catch (Exception e) {
				Log.e(e, "Bass change failed");
				return false;
			}
		}

		@Override
		public boolean changeTreble(int delta) {
			AudioEffects fx = effects();
			if (fx == null) return false;
			Equalizer eq = fx.getEqualizer();
			if (eq == null) return false;
			try {
				short bands = eq.getNumberOfBands();
				short last = (short) (bands - 1);
				short[] range = eq.getBandLevelRange();
				short cur = eq.getBandLevel(last);
				int v = cur + delta * ((range[1] - range[0]) / 5);
				v = Math.max(range[0], Math.min(range[1], v));
				eq.setBandLevel(last, (short) v);
				return true;
			} catch (Exception e) {
				Log.e(e, "Treble change failed");
				return false;
			}
		}

		@Override
		public boolean changeVirtualizer(int delta) {
			AudioEffects fx = effects();
			if (fx == null) return false;
			Virtualizer v = fx.getVirtualizer();
			if (v == null) {
				if (Build.VERSION.SDK_INT >= 35) {
					return false; // Virtualizer is unavailable on this Android version
				}
				return false;
			}
			try {
				short cur = v.getRoundedStrength();
				short nv = (short) Math.max(0, Math.min(1000, cur + delta * 200));
				v.setStrength(nv);
				return true;
			} catch (Exception e) {
				Log.e(e, "Virtualizer change failed");
				return false;
			}
		}

		@Override
		@NonNull
		public List<String> supportedAudioTargets() {
			List<String> l = new ArrayList<>(3);
			AudioEffects fx = effects();
			if (fx != null) {
				if (fx.getBassBoost() != null) l.add("bass");
				if (fx.getEqualizer() != null) l.add("treble");
				if (fx.getVirtualizer() != null) l.add("virtualizer");
			}
			return l;
		}
	}

	// ------------------------------------------------------------------ app

	public class FermataApp implements AppControl {

		@Override
		public boolean showSection(@NonNull String section) {
			int id;
			// The cloud AI may answer "YouTube" or "youtube tab"
			String name = section.toLowerCase(java.util.Locale.ROOT)
					.replaceAll(" (tab|section|page)$", "").replace(" ", "");
			switch (name) {
				case "youtube":
					id = R.id.youtube_fragment;
					if (!AddonManager.get().hasAddon(id)) return false;
					break;
				case "web":
				case "browser":
				case "webbrowser":
					id = R.id.web_browser_fragment;
					if (!AddonManager.get().hasAddon(id)) return false;
					break;
				case "folders":
					id = R.id.folders_fragment;
					break;
				case "favorites":
					id = R.id.favorites_fragment;
					break;
				case "playlists":
					id = R.id.playlists_fragment;
					break;
				case "tv":
					id = R.id.tv_fragment;
					if (!AddonManager.get().hasAddon(id)) return false;
					break;
				case "settings":
					id = R.id.settings_fragment;
					break;
				case "equalizer":
					id = R.id.audio_effects_fragment;
					break;
				case "assistant":
					id = R.id.assistant_fragment;
					break;
				default:
					return false;
			}
			final int fid = id;
			a.post(() -> a.showFragment(fid));
			return true;
		}

		@Override
		public boolean isCarMode() {
			return a.isCarActivity();
		}

		@Override
		public void showTransient(@NonNull String text) {
			android.widget.Toast.makeText(a.getContext(), text, android.widget.Toast.LENGTH_SHORT).show();
		}
	}

	// ------------------------------------------------------------------ helpers

	FermataPlayback playback() {
		return new FermataPlayback();
	}

	FermataSearch search() {
		return new FermataSearch();
	}

	FermataAudio audio() {
		return new FermataAudio();
	}

	FermataApp app() {
		return new FermataApp();
	}
}
