package me.aap.fermata.ai;

import java.util.List;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import me.aap.fermata.media.lib.MediaLib;
import me.aap.utils.async.FutureSupplier;

/**
 * The controller interfaces the AI commands are executed through. The assistant never reaches
 * into the engines or services directly - everything goes through these narrow, validated
 * surfaces, implemented by {@link FermataControllers} on top of the real Fermata APIs.
 *
 * @author Fermata AI assistant
 */
public interface AssistantControls {

	/** Playback commands, backed by the real {@code MediaSessionCallback}. */
	interface PlaybackControl {
		void play();

		void pause();

		void stop();

		void next();

		void previous();

		/** Relative seek in seconds; positive - forward, negative - back. */
		boolean seek(int seconds);

		/** Absolute seek in seconds. */
		boolean seekTo(long seconds);

		boolean setSpeed(float speed);

		boolean isPlaying();

		boolean hasCurrentItem();

		@Nullable
		String getCurrentTitle();

		@Nullable
		String getCurrentArtist();

		long getPosition();

		long getDuration();

		/** Plays the given real library item, remembering its position. */
		void playItem(@NonNull MediaLib.PlayableItem item);

		/** True when seeking is supported by the current media. */
		boolean isSeekable();
	}

	/** Media search and library access, backed by the real {@code MediaLib}. */
	interface MediaSearchControl {
		/** Real metadata search across the media library. */
		@NonNull
		FutureSupplier<List<MediaLib.PlayableItem>> search(@NonNull String query);

		/** Favorites as real library items. */
		@NonNull
		FutureSupplier<List<MediaLib.PlayableItem>> getFavorites();

		/** Folders content (local media). */
		@NonNull
		FutureSupplier<List<MediaLib.PlayableItem>> getLocalMedia();

		/** Playlists as real library items. */
		@NonNull
		FutureSupplier<List<MediaLib.PlayableItem>> getPlaylists();

		/** The last played item, for "resume where I left off". */
		@NonNull
		FutureSupplier<MediaLib.PlayableItem> getLastPlayed();

		/** The TV/IPTV root channels, empty when the TV addon is not installed. */
		@NonNull
		FutureSupplier<List<MediaLib.PlayableItem>> getTvChannels();

		/** True when the IPTV addon is available. */
		boolean hasTv();

		/** Adds/removes the item to/from the real favorites. */
		void toggleFavorite(@NonNull MediaLib.PlayableItem item, boolean add);

		@Nullable
		String getItemName(@NonNull MediaLib.Item item);

		@Nullable
		String getItemArtist(@NonNull MediaLib.Item item);

		/** Position within the item the user stopped at, -1 when unknown. */
		long getLastPosition(@NonNull MediaLib.PlayableItem item);
	}

	/** Volume and audio effects, backed by {@code AudioManager} and the real {@code AudioEffects}. */
	interface AudioControl {
		boolean changeVolume(int delta);

		int getVolumePercent();

		/** @return true when an equalizer is available on this device and session. */
		boolean hasEqualizer();

		boolean changeBass(int delta);

		boolean changeTreble(int delta);

		boolean changeVirtualizer(int delta);

		@NonNull
		List<String> supportedAudioTargets();
	}

	/** Application-level commands: sections, history view, car mode. */
	interface AppControl {
		/** Opens a section by the {@code section} slot value; false when not supported. */
		boolean showSection(@NonNull String section);

		boolean isCarMode();

		/** Shows a short non-blocking confirmation (toast / overlay). */
		void showTransient(@NonNull String text);
	}
}
