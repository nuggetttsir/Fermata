package me.aap.fermata.ai;

import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;

import java.util.Arrays;
import java.util.Calendar;

import androidx.annotation.NonNull;

import me.aap.utils.function.BooleanSupplier;
import me.aap.utils.function.IntSupplier;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore.Pref;

/**
 * Explicitly-permitted context signals used for contextual recommendations: time of day,
 * network connectivity, Bluetooth presence and the user's own session/trip settings.
 * No location, no driving telemetry, no sensors - the assistant must not collect what it
 * does not need.
 *
 * @author Fermata AI assistant
 */
public class ContextManager implements AssistantPrefs {

	public enum TimeOfDay {MORNING, AFTERNOON, EVENING, NIGHT}

	/** Immutable snapshot of the current context. */
	public static final class ContextInfo {
		public final TimeOfDay timeOfDay;
		public final boolean online;
		public final boolean bluetoothConnected;
		public final boolean carMode;
		public final int sessionMinutes;   // user-declared expected listening time
		public final int tripMinutes;      // user-declared trip length, 0 = unknown
		public final boolean playbackActive;

		ContextInfo(TimeOfDay timeOfDay, boolean online, boolean bluetoothConnected,
								boolean carMode, int sessionMinutes, int tripMinutes, boolean playbackActive) {
			this.timeOfDay = timeOfDay;
			this.online = online;
			this.bluetoothConnected = bluetoothConnected;
			this.carMode = carMode;
			this.sessionMinutes = sessionMinutes;
			this.tripMinutes = tripMinutes;
			this.playbackActive = playbackActive;
		}

		/** Effective listening time the assistant may plan content for. */
		public int listeningMinutes() {
			return (tripMinutes > 0) ? tripMinutes : sessionMinutes;
		}
	}

	/** Everything {@link ContextManager} needs from the app, so it stays testable. */
	public interface Owner {
		@NonNull
		Context getContext();

		boolean isPlaybackActive();

		boolean getBooleanPref(Pref<BooleanSupplier> pref);

		int getIntPref(Pref<IntSupplier> pref);
	}

	private final Owner owner;

	public ContextManager(@NonNull Owner owner) {
		this.owner = owner;
	}

	public boolean isEnabled() {
		return owner.getBooleanPref(CONTEXT_ENABLED);
	}

	@NonNull
	public ContextInfo snapshot() {
		Context ctx = owner.getContext();
		TimeOfDay tod = timeOfDay();
		boolean online = isOnline(ctx);
		int session = owner.getIntPref(SESSION_MINUTES);
		int trip = owner.getIntPref(TRIP_MINUTES);
		boolean playback = owner.isPlaybackActive();
		if (!isEnabled()) {
			// Even with context disabled, the assistant still must know whether it may suggest
			// network content - that is a hard requirement, not profiling.
			return new ContextInfo(tod, online, false, false, 0, 0, playback);
		}
		return new ContextInfo(tod, online, isBluetoothConnected(ctx), me.aap.fermata.BuildConfig.AUTO,
				session, trip, playback);
	}

	private static TimeOfDay timeOfDay() {
		int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
		if ((h >= 6) && (h < 12)) return TimeOfDay.MORNING;
		if ((h >= 12) && (h < 18)) return TimeOfDay.AFTERNOON;
		if ((h >= 18) && (h < 23)) return TimeOfDay.EVENING;
		return TimeOfDay.NIGHT;
	}

	private static boolean isOnline(Context ctx) {
		try {
			android.net.ConnectivityManager cm =
					(android.net.ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
			if (cm == null) return false;
			android.net.NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
			return (caps != null) && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
		} catch (Exception e) {
			Log.d("Connectivity check failed: ", e);
			return false;
		}
	}

	private static boolean isBluetoothConnected(Context ctx) {
		try {
			// The audio manager - the common car case, no permission needed.
			AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
			if (am == null) return false;
			AudioDeviceInfo[] devices = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
			if (devices == null) return false;
			return Arrays.stream(devices).anyMatch(d -> (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) ||
					(d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO));
		} catch (Exception e) {
			Log.d("Bluetooth check failed: ", e);
			return false;
		}
	}
}
