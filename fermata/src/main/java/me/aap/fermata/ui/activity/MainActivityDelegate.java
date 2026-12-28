package me.aap.fermata.ui.activity;

import static android.app.PendingIntent.FLAG_IMMUTABLE;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.provider.Settings.System.SCREEN_BRIGHTNESS;
import static android.util.Base64.URL_SAFE;
import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD;
import static android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
import static android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED;
import static android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static me.aap.fermata.BuildConfig.AUTO;
import static me.aap.fermata.action.KeyEventHandler.handleKeyEvent;
import static me.aap.fermata.ui.activity.MainActivityPrefs.BRIGHTNESS;
import static me.aap.fermata.ui.activity.MainActivityPrefs.CHANGE_BRIGHTNESS;
import static me.aap.fermata.ui.activity.MainActivityPrefs.CLOCK_POS;
import static me.aap.fermata.ui.activity.MainActivityPrefs.LOCALE;
import static me.aap.fermata.ui.activity.MainActivityPrefs.VOICE_CONTROL_SUBST;
import static me.aap.fermata.ui.activity.MainActivityPrefs.VOICE_CONTROl_ENABLED;
import static me.aap.fermata.ui.activity.MainActivityPrefs.VOICE_CONTROl_FB;
import static me.aap.utils.async.Completed.completed;
import static me.aap.utils.async.Completed.completedVoid;
import static me.aap.utils.async.Completed.failed;
import static me.aap.utils.function.ResultConsumer.Cancel.isCancellation;
import static me.aap.utils.ui.UiUtils.ID_NULL;
import static me.aap.utils.ui.UiUtils.showAlert;
import static me.aap.utils.ui.UiUtils.toIntPx;
import static me.aap.utils.ui.activity.ActivityListener.FRAGMENT_CONTENT_CHANGED;

import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.graphics.drawable.GradientDrawable;
import android.Manifest;
import android.Manifest.permission;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.net.Uri;
import android.os.Build.VERSION;
import android.os.Build.VERSION_CODES;
import android.os.Bundle;
import android.os.OperationCanceledException;
import android.os.SystemClock;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.support.v4.media.session.PlaybackStateCompat;
import android.text.TextUtils;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.EditText;

import androidx.annotation.LayoutRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StyleRes;
import androidx.appcompat.widget.AppCompatImageView;
import androidx.appcompat.widget.LinearLayoutCompat;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.ContentLoadingProgressBar;
import androidx.fragment.app.Fragment;

import com.google.android.material.textview.MaterialTextView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.action.Action;
import me.aap.fermata.action.Key;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.FermataActivityAddon;
import me.aap.fermata.addon.FermataAddon;
import me.aap.fermata.addon.FermataFragmentAddon;
import me.aap.fermata.addon.MediaLibAddon;
import me.aap.fermata.media.engine.MediaEngineManager;
import me.aap.fermata.media.lib.AtvInterface;
import me.aap.fermata.media.lib.DefaultMediaLib;
import me.aap.fermata.media.lib.ExportedItem;
import me.aap.fermata.media.lib.ExtRoot;
import me.aap.fermata.media.lib.IntentPlayable;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.BrowsableItem;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.media.lib.SearchFolder;
import me.aap.fermata.media.pref.PlaybackControlPrefs;
import me.aap.fermata.media.service.FermataServiceUiBinder;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.media.service.MediaSessionCallbackAssistant;
import me.aap.fermata.ui.fragment.AudioEffectsFragment;
import me.aap.fermata.ui.fragment.FavoritesFragment;
import me.aap.fermata.ui.fragment.FoldersFragment;
import me.aap.fermata.ui.fragment.MainActivityFragment;
import me.aap.fermata.ui.fragment.MediaLibFragment;
import me.aap.fermata.ui.fragment.NavBarMediator;
import me.aap.fermata.ui.fragment.PlaylistsFragment;
import me.aap.fermata.ui.fragment.SettingsFragment;
import me.aap.fermata.ui.fragment.SubtitlesFragment;
import me.aap.fermata.ui.view.BodyLayout;
import me.aap.fermata.ui.view.ControlPanelView;
import me.aap.fermata.ui.view.VideoView;
import me.aap.utils.app.App;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.async.Promise;
import me.aap.utils.concurrent.HandlerExecutor;
import me.aap.utils.event.ListenerLeakDetector;
import me.aap.utils.function.Cancellable;
import me.aap.utils.function.Function;
import me.aap.utils.function.IntObjectFunction;
import me.aap.utils.function.Supplier;
import me.aap.utils.log.Log;
import me.aap.utils.misc.MiscUtils;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.ui.UiUtils;
import me.aap.utils.ui.activity.ActivityDelegate;
import me.aap.utils.ui.activity.AppActivity;
import me.aap.utils.ui.fragment.ActivityFragment;
import me.aap.utils.ui.menu.OverlayMenu;
import me.aap.utils.ui.view.DialogBuilder;
import me.aap.utils.ui.view.FloatingButton;
import me.aap.utils.ui.view.NavBarView;
import me.aap.utils.ui.view.ToolBarView;

/**
 * @author Andrey Pavlenko
 */
public class MainActivityDelegate extends ActivityDelegate
                implements MediaSessionCallbackAssistant, PreferenceStore.Listener {
        public static final String INTENT_ACTION_OPEN = "open";
        public static final String INTENT_ACTION_PLAY = "play";
        public static final String INTENT_ACTION_UPDATE = "update";
        public static final String INTENT_ACTION_FINISH = "finish";
        private static final String INTENT_SCHEME = "fermata";
        private final HandlerExecutor handler = new HandlerExecutor(App.get().getHandler().getLooper());
        private final NavBarMediator navBarMediator = new NavBarMediator();
        private final FermataServiceUiBinder mediaServiceBinder;
        private ToolBarView toolBar;
        private NavBarView navBar;
        private BodyLayout body;
        private ControlPanelView controlPanel;
        private FloatingButton floatingButton;
        private ContentLoadingProgressBar progressBar;
        private FutureSupplier<?> contentLoading;
        private boolean barsHidden;
        private boolean videoMode;
        private int brightness = 255;
        private SpeechListener speechListener;
        private GridOverlay gridOverlay;
        private VoiceCommandHandler voiceCommandHandler;
        /** Listens for the wake word ("hey") while the voice control is off: hears it and starts the voice control. */
        private WakeWordListener wakeWordListener;
        private static final long MEDIA_BUTTONS_REFRESH_INTERVAL = 500;
        private final Runnable refreshMediaButtons = new Runnable() {
                @Override
                public void run() {
                        // Not while the voice control is listening. The wake word listens almost all the time
                        // the app is on screen, so it must not stop this: the keys would stop reaching the app
                        // until something is played. Only the audio focus is left to it.
                        if (speechListener == null) {
                                boolean wakeWord = (wakeWordListener != null) && wakeWordListener.isRunning();
                                getMediaSessionCallback().refreshMediaButtons(!wakeWord);
                        }
                        getHandler().postDelayed(this, MEDIA_BUTTONS_REFRESH_INTERVAL);
                }
        };

        public MainActivityDelegate(AppActivity activity, FermataServiceUiBinder binder) {
                super(activity);
                mediaServiceBinder = binder;
                wakeWordListener = new WakeWordListener();
        }

        @NonNull
        public static MainActivityDelegate get(Context ctx) {
                return (MainActivityDelegate) ActivityDelegate.get(ctx);
        }

        @NonNull
        @SuppressWarnings("unchecked")
        public static FutureSupplier<MainActivityDelegate> getActivityDelegate(Context ctx) {
                return (FutureSupplier<MainActivityDelegate>) ActivityDelegate.getActivityDelegate(ctx);
        }

        public static Context attachBaseContext(Context ctx) {
                MainActivityPrefs prefs = Prefs.instance;
                if (!prefs.hasPref(LOCALE)) return ctx;

                var cfg = ctx.getResources().getConfiguration();
                var loc = prefs.getLocalePref();
                cfg.setLocale(loc);
                Locale.setDefault(loc);
                return ctx.createConfigurationContext(cfg);
        }

        public static Uri toIntentUri(String action, String itemId) {
                String id = Base64.encodeToString(itemId.getBytes(US_ASCII), URL_SAFE);
                return new Uri.Builder().scheme(INTENT_SCHEME).authority(action).path(id).build();
        }

        @Nullable
        public static String intentUriToId(Uri u) {
                if ((u == null) || !INTENT_SCHEME.equals(u.getScheme())) return null;
                String id = u.getPath();
                return (id == null) ? null : new String(Base64.decode(id.substring(1), URL_SAFE), US_ASCII);
        }

        @Nullable
        public static String intentUriToAction(Uri u) {
                return (u != null) && INTENT_SCHEME.equals(u.getScheme()) ? u.getHost() : null;
        }

        @Override
        public void onActivityCreate(@Nullable Bundle state) {
                super.onActivityCreate(state);
                Intent intent = getIntent();
                if ((intent != null) && INTENT_ACTION_FINISH.equals(intent.getAction())) {
                        finish();
                        return;
                }

                getPrefs().addBroadcastListener(this);
                int navId;
                int fragmentId;

                if (state != null) {
                        navId = state.getInt("navId", ID_NULL);
                        fragmentId = state.getInt("fragmentId", ID_NULL);
                } else {
                        navId = ID_NULL;
                        fragmentId = ID_NULL;
                }

                AppActivity a = getAppActivity();
                FermataServiceUiBinder b = getMediaServiceBinder();
                Context ctx = a.getContext();
                b.getMediaSessionCallback().getSession().setSessionActivity(
                                PendingIntent.getActivity(ctx, 0, new Intent(ctx, a.getClass()), FLAG_IMMUTABLE));
                b.getMediaSessionCallback().addAssistant(this, isCarActivityNotMirror() ? 0 : 1);
                if (b.getCurrentItem() == null) b.getMediaSessionCallback().onPrepare();
                init();

                for (FermataAddon addon : AddonManager.get().getAddons()) {
                        if (addon instanceof FermataActivityAddon)
                                ((FermataActivityAddon) addon).onActivityCreate(this);
                }

                String[] perms = getRequiredPermissions();
                a.checkPermissions(perms).onCompletion((result, fail) -> {
                        if (fail != null) {
                                if (!isCarActivityNotMirror()) Log.e(fail);
                        } else {
                                Log.d("Requested permissions: ", Arrays.toString(perms),
                                                ". Result: " + Arrays.toString(result));
                        }

                        if (fragmentId != ID_NULL) {
                                setActiveNavItemId(navId);
                                showFragment(fragmentId);
                                return;
                        }

                        if ((intent != null) && !Intent.ACTION_MAIN.equals(intent.getAction())) {
                                handleIntent(intent).onCompletion((r, err) -> {
                                        if (err != null) Log.e(err, "Failed to handle intent ", intent);
                                        if ((r == null) || !r) defaultIntent();
                                });
                        } else {
                                defaultIntent();
                        }
                });
        }

        @Override
        protected void onActivityNewIntent(Intent intent) {
                super.onActivityNewIntent(intent);
                handleIntent(intent);
        }

        private FutureSupplier<Boolean> handleIntent(Intent intent) {
                if (INTENT_ACTION_FINISH.equals(intent.getAction())) {
                        finish();
                        return completed(true);
                }

                for (FermataAddon a : AddonManager.get().getAddons()) {
                        if (a.handleIntent(this, intent)) return completed(true);
                }

                Uri u = intent.getData();

                if (u != null) {
                        if (INTENT_SCHEME.equals(u.getScheme())) {
                                String action = u.getHost();
                                if (action == null) return completed(false);
                                String id = u.getPath();
                                if (id == null) return completed(false);
                                id = new String(Base64.decode(id.substring(1), URL_SAFE), US_ASCII);

                                if (INTENT_ACTION_OPEN.equals(action)) {
                                        goToItem(id).map(MiscUtils::nonNull);
                                        return completed(true);
                                } else if (INTENT_ACTION_PLAY.equals(action)) {
                                        goToItem(id).map(i -> {
                                                if (!(i instanceof PlayableItem)) return false;
                                                getMediaServiceBinder().playItem((PlayableItem) i);
                                                return true;
                                        });
                                        return completed(true);
                                }
                        } else if (Intent.ACTION_VIEW.equals(intent.getAction())) {
                                PlayableItem i = new IntentPlayable(this, u);
                                getMediaServiceBinder().stop();
                                post(() -> {
                                        if (!(getActiveFragment() instanceof MediaLibFragment))
                                                goToCurrent().onSuccess(v -> getMediaServiceBinder().playItem(i));
                                        else getMediaServiceBinder().playItem(i);
                                });
                        }
                }

                return completed(false);
        }

        private void defaultIntent() {
                if (getActiveFragment() != null) {
                        checkUpdates();
                        return;
                }

                String showAddon = getPrefs().getShowAddonOnStartPref();
                if (showAddon != null) {
                        FermataAddon addon = AddonManager.get().getAddon(showAddon);

                        if (addon instanceof FermataFragmentAddon) {
                                showFragment(((FermataFragmentAddon) addon).getFragmentId());
                                checkUpdates();
                                return;
                        }
                }

                FutureSupplier<Boolean> f = goToCurrent().onCompletion((ok, fail1) -> {
                        if ((fail1 != null) && !isCancellation(fail1)) {
                                Log.e(fail1, "Last played track not found");
                        }
                        if ((ok == null) || !ok) showFragment(R.id.folders_fragment);
                        checkUpdates();
                });

                if (!f.isDone() || f.isFailed() || !Boolean.TRUE.equals(f.peek())) {
                        showFragment(R.id.folders_fragment);
                        setContentLoading(f);
                }
        }

        private void checkUpdates() {
                if (!AUTO) return;
                if (getAppActivity() instanceof MainActivity a) a.uninstallControl().thenRun(() -> {
                        if (getPrefs().getCheckUpdatesPref()) a.checkUpdates();
                });
        }

        @Override
        protected void setUncaughtExceptionHandler() {
                if (!AUTO || getAppActivity().isCarActivity()) return;
                super.setUncaughtExceptionHandler();
        }

        @Override
        protected void onActivitySaveInstanceState(@NonNull Bundle outState) {
                super.onActivitySaveInstanceState(outState);
                if (isRecreating()) {
                        outState.putInt("navId", getActiveNavItemId());
                        outState.putInt("fragmentId", getActiveFragmentId());
                }
        }

        public void recreate() {
                if (AUTO && isCarActivityNotMirror()) showAlert(getContext(), R.string.please_restart_app);
                else getHandler().post(super::recreate);
        }

        /** The car screen is no longer visible: stop taking the media buttons back. */
        public void onCarScreenLeft() {
                getHandler().removeCallbacks(refreshMediaButtons);
                getMediaSessionCallback().onCarScreenLeft();
        }

        @Override
        public void onActivityResume() {
                super.onActivityResume();
                checkMirroringMode(true);
                if (AUTO && getAppActivity().isCarActivity())
                        getMediaServiceBinder().getMediaSessionCallback().onCarScreenShown();
                // Once the app has been opened, always keep receiving the media buttons, even when nothing is
                // playing, so that the one set to "Activate voice control" works
                getMediaServiceBinder().getMediaSessionCallback().setKeepSessionActive(true);
                // Web pages take the audio focus and drop it again, which loses the media buttons
                getHandler().removeCallbacks(refreshMediaButtons);
                getHandler().postDelayed(refreshMediaButtons, MEDIA_BUTTONS_REFRESH_INTERVAL);
                for (FermataAddon addon : AddonManager.get().getAddons()) {
                        if (addon instanceof FermataActivityAddon)
                                ((FermataActivityAddon) addon).onActivityResume(this);
                }
                // The wake word ("hey") starts the voice control while it's off: it listens while the
                // screen is shown
                wakeWordListener.resume();
        }

        @Override
        protected void onActivityPause() {
                super.onActivityPause();
                getHandler().removeCallbacks(refreshMediaButtons);
                // Leaving the screen stops the regular refresh that keeps the media buttons (e.g. the one
                // set to "Activate voice control") reaching the app. A web page that keeps playing or was
                // just paused hands them away: let the media service take the buttons back.
                getMediaServiceBinder().getMediaSessionCallback().reclaimMediaButtons();
                // Before closeGrid() and stopVoiceControl(): the wake word must not start again after
                // them, since the screen is left
                wakeWordListener.pause();
                closeGrid();
                stopVoiceControl();
                var ai = me.aap.fermata.ai.AssistantManager.get(this);
                if (ai != null) ai.stopTalk();
                for (FermataAddon addon : AddonManager.get().getAddons()) {
                        if (addon instanceof FermataActivityAddon)
                                ((FermataActivityAddon) addon).onActivityPause(this);
                }
        }

        @Override
        public void onActivityDestroy() {
                super.onActivityDestroy();
                getHandler().removeCallbacks(refreshMediaButtons);
                // Before closeGrid() and speechListener.destroy(): the wake word must not start again
                // after them, since the screen is gone
                wakeWordListener.pause();
                closeGrid();
                handler.close();
                getMediaServiceBinder().getMediaSessionCallback().removeAssistant(this);
                getPrefs().removeBroadcastListener(this);
                if (speechListener != null) speechListener.destroy();
                // Release the AI assistant resources bound to this activity (TTS engine, listeners)
                {
                        me.aap.fermata.ai.AssistantManager am = me.aap.fermata.ai.AssistantManager.get(this);
                        if (am != null) am.destroy();
                }

                for (FermataAddon addon : AddonManager.get().getAddons()) {
                        if (addon instanceof FermataActivityAddon)
                                ((FermataActivityAddon) addon).onActivityDestroy(this);
                }

                if (me.aap.utils.BuildConfig.D) {
                        boolean leaks = ListenerLeakDetector.hasLeaks((b, l) -> {
                                if (l instanceof ExportedItem.ListenerWrapper)
                                        l = ((ExportedItem.ListenerWrapper) l).getListener();
                                if (l instanceof Key.PrefsListener) return false;
                                if (l instanceof FermataAddon) return false;
                                if (l instanceof AtvInterface) return false;
                                if ((l instanceof DefaultMediaLib) && (b instanceof DefaultMediaLib)) return false;
                                if ((l instanceof MediaEngineManager) && (b instanceof DefaultMediaLib)) return false;
                                return (!(l instanceof AddonManager)) ||
                                                (b != FermataApplication.get().getPreferenceStore());
                        });
                        if (leaks) Log.e(new IllegalStateException("Listener leaks detected!"));
                }
        }

        public void onActivityFinish() {
                super.onActivityFinish();
        }

        @NonNull
        @Override
        public FermataActivity getAppActivity() {
                return (FermataActivity) super.getAppActivity();
        }

        public boolean isCarActivity() {
                return AUTO && getAppActivity().isCarActivity() || FermataApplication.get().isMirroringMode();
        }

        public boolean isCarActivityNotMirror() {
                return isCarActivity();
        }

        @NonNull
        public MainActivityPrefs getPrefs() {
                return Prefs.instance;
        }

        @NonNull
        public PlaybackControlPrefs getPlaybackControlPrefs() {
                return getMediaServiceBinder().getMediaSessionCallback().getPlaybackControlPrefs();
        }

        public static void setTheme(Context ctx, boolean auto) {
                @StyleRes int theme = switch (Prefs.instance.getThemePref(auto)) {
                        case MainActivityPrefs.THEME_LIGHT -> R.style.AppTheme_Light;
                        case MainActivityPrefs.THEME_SYSTEM -> {
                                if ((ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) ==
                                                Configuration.UI_MODE_NIGHT_YES)
                                        yield R.style.AppTheme_Dark;
                                else yield R.style.AppTheme_Light;
                        }
                        case MainActivityPrefs.THEME_BLACK -> R.style.AppTheme_Black;
                        case MainActivityPrefs.THEME_STAR_WARS -> R.style.AppTheme_BlackStarWars;
                        case MainActivityPrefs.THEME_PURPLE -> R.style.AppTheme_Purple;
                        case MainActivityPrefs.THEME_CLASSIC -> R.style.AppTheme_Classic;
                        default -> R.style.AppTheme_Dark;
                };
                ctx.setTheme(theme);
                if ((VERSION.SDK_INT >= VERSION_CODES.S) && (ctx instanceof Activity a)) {
                        a.getSplashScreen().setSplashScreenTheme(theme);
                }
        }

        @Override
        public boolean interceptTouchEvent(MotionEvent e, Function<MotionEvent, Boolean> view) {
                if (AUTO && (e.getAction() == MotionEvent.ACTION_DOWN)) {
                        FermataActivity a = getAppActivity();

                        if (a.isInputActive()) {
                                a.stopInput();
                                return true;
                        }
                }

                return super.interceptTouchEvent(e, view);
        }

        @Override
        public boolean isFullScreen() {
                if (videoMode || getPrefs().getFullscreenPref(this)) {
                        if (isCarActivityNotMirror()) {
                                FermataServiceUiBinder b = getMediaServiceBinder();
                                return !b.getMediaSessionCallback().getPlaybackControlPrefs().getVideoAaShowStatusPref();
                        } else {
                                return true;
                        }
                } else {
                        return false;
                }
        }

        public boolean isGridView() {
                ActivityFragment f = getActiveFragment();

                if ((f instanceof MediaLibFragment) && ((MediaLibFragment) f).isGridSupported()) {
                        return getPrefs().getGridViewPref(this);
                } else {
                        return false;
                }
        }

        @NonNull
        public FermataServiceUiBinder getMediaServiceBinder() {
                return mediaServiceBinder;
        }

        public MediaSessionCallback getMediaSessionCallback() {
                return getMediaServiceBinder().getMediaSessionCallback();
        }

        @NonNull
        public MediaLib getLib() {
                return getMediaServiceBinder().getLib();
        }

        @Nullable
        public PlayableItem getCurrentPlayable() {
                return getMediaServiceBinder().getCurrentItem();
        }

        public ToolBarView getToolBar() {
                return toolBar;
        }

        @Override
        public float getToolBarSize() {
                return getPrefs().getToolBarSizePref(this);
        }

        public NavBarView getNavBar() {
                return navBar;
        }

        @Override
        public float getNavBarSize() {
                return getPrefs().getNavBarSizePref(this);
        }

        public BodyLayout getBody() {
                return body;
        }

        public NavBarMediator getNavBarMediator() {
                return navBarMediator;
        }


        public ControlPanelView getControlPanel() {
                return controlPanel;
        }

        public FloatingButton getFloatingButton() {
                return floatingButton;
        }

        @Override
        public float getTextIconSize() {
                return getPrefs().getTextIconSizePref(this);
        }

        public boolean isBarsHidden() {
                return barsHidden;
        }

        public void setBarsHidden(boolean barsHidden) {
                App.get().getHandler().post(() -> {
                        this.barsHidden = barsHidden;
                        int visibility = barsHidden ? GONE : VISIBLE;
                        ToolBarView tb = getToolBar();
                        if (tb.getMediator() != ToolBarView.Mediator.Invisible.instance) tb.setVisibility(visibility);
                        getNavBar().setVisibility(visibility);
                });
        }

        public void setVideoMode(boolean videoMode, @Nullable VideoView v) {
                if (videoMode == this.videoMode) return;
                ControlPanelView cp = getControlPanel();

                if (videoMode) {
                        this.videoMode = true;
                        setSystemUiVisibility();
                        keepScreenOn(true);
                        cp.enableVideoMode(v);
                } else {
                        this.videoMode = false;
                        setSystemUiVisibility();
                        keepScreenOn(false);
                        if (cp != null) cp.disableVideoMode();
                }

                if (!checkMirroringMode(false)) {
                        MainActivityPrefs p = getPrefs();

                        if (p.getChangeBrightnessPref()) {
                                if (videoMode) {
                                        brightness = getBrightness();
                                        setBrightness(p.getBrightnessPref());
                                } else {
                                        setBrightness(brightness);
                                }
                        }
                        if (p.getLandscapeVideoPref()) {
                                if (videoMode) {
                                        getAppActivity().setRequestedOrientation(SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
                                } else {
                                        getAppActivity().setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR);
                                }
                        }
                }

                fireBroadcastEvent(FRAGMENT_CONTENT_CHANGED);
        }

        private boolean checkMirroringMode(boolean clearFlags) {
                if (!AUTO) return false;
                var screenOnFlags =
                                FLAG_KEEP_SCREEN_ON | FLAG_TURN_SCREEN_ON | FLAG_DISMISS_KEYGUARD | FLAG_SHOW_WHEN_LOCKED;
                var app = FermataApplication.get();
                if (!app.isMirroringMode()) {
                        if (clearFlags) getWindow().clearFlags(screenOnFlags);
                        return false;
                }
                setFullScreen(true);
                getWindow().addFlags(screenOnFlags);
                getAppActivity().setRequestedOrientation(
                                app.isMirroringLandscape() ? SCREEN_ORIENTATION_SENSOR_LANDSCAPE :
                                                SCREEN_ORIENTATION_SENSOR_PORTRAIT);
                return true;
        }

        public void keepScreenOn(boolean on) {
                if (on) getWindow().addFlags(FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(FLAG_KEEP_SCREEN_ON);
        }

        public int getBrightness() {
                return Settings.System.getInt(getContext().getContentResolver(), SCREEN_BRIGHTNESS, 255);
        }

        public void setBrightness(int br) {
                try {
                        Settings.System.putInt(getContext().getContentResolver(), SCREEN_BRIGHTNESS, br);
                } catch (SecurityException ex) {
                        Log.e(ex, "Failed to change brightness");
                }
        }

        public boolean isVideoMode() {
                return videoMode;
        }

        public void setContentLoading(FutureSupplier<?> contentLoading) {
                if (this.contentLoading != null) {
                        this.contentLoading.cancel();
                        this.contentLoading = null;
                }

                progressBar.hide();
                if (contentLoading.isDone()) return;
                progressBar.show();

                var cl = this.contentLoading = contentLoading.main();
                cl.onCompletion((r, f) -> {
                        if ((f != null) && !isCancellation(f)) Log.d(f);
                        if (this.contentLoading == cl) {
                                this.contentLoading = null;
                                progressBar.hide();
                        }
                });
        }

        public void backToNavFragment() {
                int id = getActiveNavItemId();
                showFragment((id == ID_NULL) ? R.id.folders_fragment : id);
        }

        @Override
        protected int getFrameContainerId() {
                return R.id.frame_layout;
        }

        @Nullable
        @Override
        public ActivityFragment showFragment(int id, Object input) {
                BodyLayout b = getBody();
                if (b.isVideoMode()) b.setMode(BodyLayout.Mode.BOTH);
                return super.showFragment(id, input);
        }

        protected ActivityFragment createFragment(int id) {
                if (id == R.id.folders_fragment) {
                        return new FoldersFragment();
                } else if (id == R.id.favorites_fragment) {
                        return new FavoritesFragment();
                } else if (id == R.id.playlists_fragment) {
                        return new PlaylistsFragment();
                } else if (id == R.id.settings_fragment) {
                        return new SettingsFragment();
                } else if (id == R.id.audio_effects_fragment) {
                        return new AudioEffectsFragment();
                } else if (id == R.id.subtitles_fragment) {
                        return new SubtitlesFragment();
                } else if (id == R.id.color_picker_fragment) {
                        return new me.aap.fermata.ui.fragment.ColorPickerFragment();
                } else if (id == R.id.assistant_fragment) {
                        return new me.aap.fermata.ai.AssistantFragment();
                }
                ActivityFragment f = FermataApplication.get().getAddonManager().createFragment(id);
                return (f != null) ? f : super.createFragment(id);
        }

        @Nullable
        public MediaLibFragment getActiveMediaLibFragment() {
                ActivityFragment f = getActiveFragment();
                return (f instanceof MediaLibFragment) ? (MediaLibFragment) f : null;
        }

        @Nullable
        public MainActivityFragment getActiveMainActivityFragment() {
                ActivityFragment f = getActiveFragment();
                return (f instanceof MainActivityFragment) ? (MainActivityFragment) f : null;
        }

        @Nullable
        public MediaLibFragment getMediaLibFragment(int id) {
                for (Fragment f : getSupportFragmentManager().getFragments()) {
                        if (!(f instanceof MediaLibFragment m)) continue;
                        if (m.getFragmentId() == id) return m;
                }

                return null;
        }

        public boolean hasCurrent() {
                PlayableItem pi = getMediaServiceBinder().getCurrentItem();
                return (pi != null) || (getLib().getPrefs().getLastPlayedItemPref() != null);
        }

        public FutureSupplier<Boolean> goToCurrent() {
                PlayableItem pi = getMediaServiceBinder().getCurrentItem();
                return ((pi == null) || (pi.isExternal())) ?
                                getLib().getLastPlayedItem().main().map(this::goToItem) : completed(goToItem(pi));
        }

        public FutureSupplier<Item> goToItem(String id) {
                return getLib().getItem(id).main(getHandler()).map(i -> goToItem(i) ? i : null);
        }

        public boolean goToItem(Item i) {
                if (i == null) return false;
                BrowsableItem root = i.getRoot();

                if (root instanceof MediaLib.Folders) {
                        showFragment(R.id.folders_fragment);
                } else if (root instanceof MediaLib.Favorites) {
                        showFragment(R.id.favorites_fragment);
                } else if (root instanceof MediaLib.Playlists) {
                        showFragment(R.id.playlists_fragment);
                } else if (root instanceof ExtRoot) {
                        if ("youtube".equals(root.getId())) {
                                showFragment(R.id.youtube_fragment);
                                return true;
                        }
                } else {
                        MediaLibAddon a = AddonManager.get().getMediaLibAddon(root);
                        if (a != null) {
                                showFragment(a.getFragmentId());
                        } else {
                                Log.d("Unsupported item: ", i);
                                return false;
                        }
                }

                FermataApplication.get().getHandler().post(() -> {
                        ActivityFragment f = getActiveFragment();
                        if (!(f instanceof MediaLibFragment)) return;
                        if (i instanceof PlayableItem) ((MediaLibFragment) f).revealItem(i);
                        else if (i instanceof BrowsableItem) ((MediaLibFragment) f).openItem((BrowsableItem) i);
                });

                return true;
        }

        @Override
        protected boolean exitOnBackPressed() {
                return !isCarActivityNotMirror();
        }

        @Override
        public OverlayMenu createMenu(View anchor) {
                return findViewById(R.id.context_menu);
        }

        public OverlayMenu getContextMenu() {
                return findViewById(R.id.context_menu);
        }

        public OverlayMenu getToolBarMenu() {
                return findViewById(R.id.tool_menu);
        }

        private void closeGrid() {
                if (gridOverlay != null) gridOverlay.close();
                gridOverlay = null;
        }

        /** The numbered grid has closed itself ("hide", the back key): the wake word listens again. */
        void gridClosed() {
                gridOverlay = null;
                wakeWordListener.tryStart();
        }

        private void openGrid(List<String> cmd, String lang) {
                closeGrid();
                if (getAppActivity().getWindow().getDecorView() instanceof ViewGroup root) {
                        gridOverlay = new GridOverlay(this, getContext(), root);
                        gridOverlay.open(cmd, lang);
                }
        }

        @Override
        public void startAiAssistant() {
            stopVoiceControl();
            closeGrid();
            me.aap.fermata.ai.AssistantManager.obtain(this).toggleTalk();
        }

        public void pauseWakeWord() {
            wakeWordListener.stop();
        }

        public void resumeWakeWord() {
            wakeWordListener.tryStart();
        }

        /** Opens the numbered grid: "grid" or "numbers". */
        public void openScreenGrid(String what) {
            wakeWordListener.stop();
            openGrid(java.util.Collections.singletonList(what), getPrefs().getVoiceControlLang(this));
        }

        /** Scrolls with a swipe in the middle of the screen: "up", "down", "left" or "right". */
        public boolean swipeScreen(String dir) {
            if (!(getAppActivity().getWindow().getDecorView() instanceof ViewGroup root)) return false;
            float w = root.getWidth(), h = root.getHeight();
            // The finger moves opposite to the direction you want to see
            int dx = dir.equals("left") ? 1 : dir.equals("right") ? -1 : 0;
            int dy = dir.equals("up") ? 1 : dir.equals("down") ? -1 : 0;
            float x = w / 2 - dx * w * 0.25f, y = h / 2 - dy * h * 0.25f;
            long down = android.os.SystemClock.uptimeMillis();
            for (int i = 0; i <= 11; i++) {
                int action = (i == 0) ? android.view.MotionEvent.ACTION_DOWN :
                        (i == 11) ? android.view.MotionEvent.ACTION_UP : android.view.MotionEvent.ACTION_MOVE;
                float f = Math.min(i, 10) / 10f;
                float px = x + dx * w * 0.5f * f, py = y + dy * h * 0.5f * f;
                getHandler().postDelayed(() -> {
                    var e = android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(),
                            action, px, py, 0);
                    e.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                    root.dispatchTouchEvent(e);
                    e.recycle();
                }, 30L * i);
            }
            return true;
        }

        public void startVoiceAssistant() {
                // The voice control that keeps on listening stops when the control that started it is used
                // again: what was paused for the listening goes on again, and nothing starts over
                if (stopVoiceControl()) return;
                ActivityFragment f = getActiveFragment();
                if (!(f instanceof MainActivityFragment) || !((MainActivityFragment) f).startVoiceAssistant())
                        voiceSearch(getCurrentFocus());
        }

        private VoiceCommandHandler voiceHandler() {
                VoiceCommandHandler h = voiceCommandHandler;
                if (h == null) h = voiceCommandHandler = new VoiceCommandHandler(this);
                return h;
        }

        /**
         * Runs one of the app-wide voice commands (play favorites, show current track, "play favorites
         * jazz", "find YouTube cats", chat) that also make sense on the web tabs.
         *
         * @return false if it's not one of them
         */
        public boolean runGlobalVoiceCommand(String cmd) {
                return voiceHandler().handleGlobal(cmd, true);
        }

        /** Tells whether it's one of the app-wide voice commands, without running it. */
        public boolean isGlobalVoiceCommand(String cmd) {
                return voiceHandler().handleGlobal(cmd, false);
        }

        /**
         * Starts the voice control: what is said is run as a command of the app, and the listening goes
         * on for the next command, the way the numbered grid does. With a text field in focus (or the
         * text input of the car screen open) what is said is typed in instead: every utterance is added
         * to the text of the field, and the listening goes on until "stop listening" is said.
         */
        private void voiceSearch(View focus) {
                if (focus instanceof EditText) {
                        EditText et = (EditText) focus;
                        startVoiceControl(q -> {
                                if ((q == null) || q.isEmpty() || q.get(0).isBlank()) return;
                                SpeechListener l = speechListener;
                                if (l == null) return;
                                if (!et.isAttachedToWindow()) {
                                        l.destroy(); // the field is gone: the dictation is over
                                        return;
                                }
                                typeIn(et, q.get(0));
                        }, false);
                } else if (getAppActivity().isInputActive()) {
                        StringBuilder typed = new StringBuilder();
                        startVoiceControl(q -> {
                                if ((q == null) || q.isEmpty() || q.get(0).isBlank()) return;
                                SpeechListener l = speechListener;
                                if (l == null) return;
                                if (!getAppActivity().isInputActive()) {
                                        l.destroy(); // the input was confirmed and closed
                                        return;
                                }
                                if (typed.length() > 0) typed.append(' ');
                                typed.append(q.get(0));
                                getAppActivity().setTextInput(typed.toString());
                        }, false);
                } else {
                        startVoiceControl(q -> {
                                if ((q == null) || q.isEmpty()) return;
                                SpeechListener l = speechListener;
                                if (l == null) return;
                                runVoiceCommand(q.get(0), l);
                        }, true);
                }
        }

        /** Adds one dictated utterance to the text of the field, the way a keyboard would. */
        private static void typeIn(EditText et, String t) {
                CharSequence old = et.getText();
                et.setText(TextUtils.isEmpty(old) ? t : old + " " + t);
                et.requestFocus();
        }

        /**
         * Runs a spoken command of the voice control that goes on listening. While something is playing,
         * the microphone may be hearing the playback itself, so what was said isn't taken for the title
         * of something to play unless "play", "find" or "open" is said. Saying "play" ends the listening:
         * the playback starts again, and nothing is listened for after. When the command shows a tab with
         * a voice control of its own (the web pages, the chat), the listening goes on, and what is said
         * from now on is run by that tab: the commands follow the tab (see {@link SpeechListener#runCommand}).
         */
        private void runVoiceCommand(String cmd, SpeechListener l) {
                VoiceCommandHandler h = voiceHandler();
                MediaSessionCallback cb = getMediaSessionCallback();
                boolean silent = !(cb.isPlaying() || cb.isWebAudioActive());
                boolean handled = h.handle(cmd, silent);
                // "pause" and "stop" mean it: the playback isn't resumed when the listening is over
                if (h.isPauseOrStop(cmd)) l.keepPaused();
                // "play" starts the playback again: there is nothing left to listen for
                else if (h.isPlay(cmd)) l.keepPaused();
                if (!handled) {
                        // Unhandled by the classic voice control: give the AI assistant a chance,
                        // when enabled. It answers with speech and adds a turn to its own UI.
                        me.aap.fermata.ai.AssistantManager am = me.aap.fermata.ai.AssistantManager.get(this);
                        if ((am != null) && am.isEnabled()) {
                                am.processText(cmd, true);
                                if (isVoiceAssistantTab()) l.followActiveTab();
                                return;
                        }
                        l.show("? " + cmd);
                }
                if (isVoiceAssistantTab()) l.followActiveTab();
        }

        private boolean isVoiceAssistantTab() {
                ActivityFragment f = getActiveFragment();
                return (f instanceof MainActivityFragment) && ((MainActivityFragment) f).hasVoiceAssistant();
        }

        /**
         * The voice control that, like the numbered grid, keeps on listening after every command, until
         * "stop listening" or "play" is said, the screen is left, or the control that started it is used
         * again.
         */
        private void startVoiceControl(Consumer<List<String>> onCommand, boolean followTab) {
                startSpeechRecognizer(null, false, onCommand, followTab);
        }

        /**
         * Ends the voice control that keeps on listening, if there is one.
         *
         * @return true if there was one, and it has been ended
         */
        public boolean stopVoiceControl() {
                SpeechListener l = speechListener;
                if ((l == null) || !l.keepsListening()) return false;
                l.destroy();
                return true;
        }

        /**
         * Ends the voice control that keeps on listening after "play": what was asked to play is
         * playing already (the video of the web page, the music of the app), so there is nothing left
         * to listen for. Unlike {@link #stopVoiceControl()}, the playback that was paused for the
         * listening isn't started again - what was said to play is playing.
         */
        public void finishVoiceControl() {
                SpeechListener l = speechListener;
                if ((l == null) || !l.keepsListening()) return;
                l.keepPaused();
        }

        /** Tells whether the voice control that keeps on listening is on right now. */
        public boolean isVoiceControlActive() {
                SpeechListener l = speechListener;
                return (l != null) && l.keepsListening();
        }

        public FutureSupplier<List<String>> startSpeechRecognizer() {
                return startSpeechRecognizer(null, false, null);
        }

        public FutureSupplier<List<String>> startSpeechRecognizer(String locale, boolean textInput) {
                return startSpeechRecognizer(locale, textInput, null);
        }

        public FutureSupplier<List<String>> startSpeechRecognizer(String locale, boolean textInput,
                                                                                                   @Nullable Consumer<List<String>> onCommand) {
                return startSpeechRecognizer(locale, textInput, onCommand, null, false);
        }

        /**
         * The same as {@link #startSpeechRecognizer(String, boolean, Consumer)}, with
         * {@code followTab}: what is said goes to the tab shown at the moment (see
         * {@link SpeechListener#runCommand}), so that the voice control works on every tab, no matter
         * which one it was started on.
         */
        public FutureSupplier<List<String>> startSpeechRecognizer(String locale, boolean textInput,
                                                                                                   @Nullable Consumer<List<String>> onCommand,
                                                                                                   boolean followTab) {
                return startSpeechRecognizer(locale, textInput, onCommand, null, followTab);
        }

        public FutureSupplier<List<String>> startSpeechRecognizer(String locale, boolean textInput,
                                                                                                   @Nullable Consumer<List<String>> onCommand,
                                                                                                   @Nullable String firstCmd) {
                return startSpeechRecognizer(locale, textInput, onCommand, firstCmd, false);
        }

        /**
         * Starts the voice control that keeps on listening: what is said is passed to
         * {@code onCommand}, command after command, until "stop listening" or "play" is said, the screen
         * is left or the recognition keeps failing. The pill of the listening shows how to end it.
         *
         * @param firstCmd a command said together with the wake word ("hey play"): it runs as soon as
         *                 the microphone is up, before anything else is listened for
         */
        public FutureSupplier<List<String>> startSpeechRecognizer(String locale, boolean textInput,
                                                                                                   @Nullable Consumer<List<String>> onCommand,
                                                                                                   @Nullable String firstCmd,
                                                                                                   boolean followTab) {
                FutureSupplier<int[]> check =
                                isCarActivityNotMirror() ? completed(new int[]{PERMISSION_GRANTED}) :
                                                getAppActivity().checkPermissions(Manifest.permission.RECORD_AUDIO);
                return check.then(r -> {
                        if (r[0] == PERMISSION_GRANTED) return completedVoid();
                        else return failed(new IllegalStateException("Audio recording permission is not granted"));
                }).onFailure(err -> {
                        Log.e(err, "Failed to request RECORD_AUDIO permission");
                        showAlert(getContext(), R.string.err_no_audio_record_perm);
                }).then(v -> {
                        closeGrid();
                        if (speechListener != null) speechListener.destroy();
                        // The wake word hands the microphone over: it doesn't listen while the voice control
                        // does. After the destroy() above it may have started again - stop it for good
                        wakeWordListener.stop();
                        Promise<List<String>> p = new Promise<>();
                        String lang = (locale == null) ? getPrefs().getVoiceControlLang(this) : locale;
                        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
                        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
                        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                        // A second of silence ends what was said, so that the commands are done fast. A
                        // pause to think may cut it sooner than it used to: the rest of it is heard as
                        // the next command, when the listening starts again right away
                        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1000L);
                        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1000L);
                        speechListener = new SpeechListener(p, textInput, onCommand, firstCmd, followTab);
                        speechListener.start(i);
                        return p;
                });
        }

        @NonNull
        @Override
        public FutureSupplier<PlayableItem> getPrevPlayable(Item i) {
                MediaLibFragment f = getActiveMediaLibFragment();
                if (f == null) return MediaSessionCallbackAssistant.super.getPrevPlayable(i);
                BrowsableItem p = f.getAdapter().getParent();
                return (p instanceof SearchFolder) ? ((SearchFolder) p).getPrevPlayable(i) :
                                MediaSessionCallbackAssistant.super.getPrevPlayable(i);
        }

        @NonNull
        @Override
        public FutureSupplier<PlayableItem> getNextPlayable(Item i) {
                MediaLibFragment f = getActiveMediaLibFragment();
                if (f == null) return MediaSessionCallbackAssistant.super.getNextPlayable(i);
                BrowsableItem p = f.getAdapter().getParent();
                return (p instanceof SearchFolder) ? ((SearchFolder) p).getNextPlayable(i) :
                                MediaSessionCallbackAssistant.super.getNextPlayable(i);
        }

        @Override
        public EditText createEditText(Context ctx) {
                EditText t = getAppActivity().createEditText(ctx);
                if (isCarActivity() && getPrefs().getVoiceControlEnabledPref()) {
                        t.setOnLongClickListener(v -> {
                                // The dictation goes on, an utterance after another, until "stop
                                // listening" is said
                                voiceSearch(t);
                                return true;
                        });
                }
                return t;
        }

        @Override
        public DialogBuilder createDialogBuilder(Context ctx) {
                return DialogBuilder.create(getContextMenu());
        }

        public void addPlaylistMenu(OverlayMenu.Builder builder,
                                                                                                                        FutureSupplier<List<PlayableItem>> selection) {
                addPlaylistMenu(builder, () -> selection, () -> "");
        }

        public void addPlaylistMenu(OverlayMenu.Builder builder,
                                                                                                                        Supplier<FutureSupplier<List<PlayableItem>>> selection,
                                                                                                                        Supplier<? extends CharSequence> initName) {
                builder.addItem(R.id.playlist_add, R.drawable.playlist_add, R.string.playlist_add)
                                .setSubmenu(b -> createPlaylistMenu(b, selection, initName));
        }

        private void createPlaylistMenu(OverlayMenu.Builder b,
                                                                                                                                        Supplier<FutureSupplier<List<PlayableItem>>> selection,
                                                                                                                                        Supplier<? extends CharSequence> initName) {
                getLib().getPlaylists().getUnsortedChildren().main().onSuccess(playlists -> {
                        b.addItem(R.id.playlist_create, R.drawable.playlist_add, R.string.playlist_create)
                                        .setHandler(i -> createPlaylist(selection.get(), initName));

                        for (int i = 0; i < playlists.size(); i++) {
                                Playlist pl = (Playlist) playlists.get(i);
                                String name = pl.getName();
                                b.addItem(UiUtils.getArrayItemId(i), R.drawable.playlist, name)
                                                .setHandler(item -> addToPlaylist(name, selection.get()));
                        }
                });
        }

        private boolean createPlaylist(FutureSupplier<List<PlayableItem>> selection,
                                                                                                                                 Supplier<? extends CharSequence> initName) {
                UiUtils.queryText(getContext(), R.string.playlist_name, R.drawable.playlist, initName.get())
                                .onSuccess(name -> {
                                        discardSelection();
                                        if (name == null) return;

                                        getLib().getPlaylists().addItem(name)
                                                        .onFailure(err -> showAlert(getContext(), err.getMessage())).then(
                                                                        pl -> selection.main().then(items -> pl.addItems(items)
                                                                                        .onFailure(err -> showAlert(getContext(), err.getMessage())).thenRun(() -> {
                                                                                                MediaLibFragment f = getMediaLibFragment(R.id.playlists_fragment);
                                                                                                if (f != null) f.getAdapter().reload();
                                                                                        })));
                                });
                return true;
        }

        private boolean addToPlaylist(String name, FutureSupplier<List<PlayableItem>> selection) {
                discardSelection();
                getLib().getPlaylists().getUnsortedChildren().main().onSuccess(playlists -> {
                        for (Item i : getLib().getPlaylists().getUnsortedChildren().getOrThrow()) {
                                Playlist pl = (Playlist) i;

                                if (name.equals(pl.getName())) {
                                        selection.main().onSuccess(items -> {
                                                pl.addItems(items);
                                                MediaLibFragment f = getMediaLibFragment(R.id.playlists_fragment);
                                                if (f != null) f.getAdapter().reload();
                                        });
                                        break;
                                }
                        }
                });
                return true;
        }

        public void removeFromPlaylist(Playlist pl, List<PlayableItem> selection) {
                discardSelection();
                pl.removeItems(selection).onFailure(err -> showAlert(getContext(), err.getMessage()))
                                .thenRun(() -> {
                                        MediaLibFragment f = getMediaLibFragment(R.id.playlists_fragment);
                                        if (f != null) f.getAdapter().reload();
                                });
        }

        private void discardSelection() {
                ActivityFragment f = getActiveFragment();
                if (f instanceof MainActivityFragment) ((MainActivityFragment) f).discardSelection();
        }

        @Override
        protected int getExitMsg() {
                return R.string.press_back_again;
        }

        private void init() {
                FermataActivity a = getAppActivity();
                a.setContentView(getLayout());
                toolBar = a.findViewById(R.id.tool_bar);
                progressBar = a.findViewById(R.id.content_loading_progress);
                navBar = a.findViewById(R.id.nav_bar);
                body = a.findViewById(R.id.body_layout);
                controlPanel = a.findViewById(R.id.control_panel);
                floatingButton = a.findViewById(R.id.floating_button);
                floatingButton.setScale(getPrefs().getTextIconSizePref(this));
                controlPanel.bind(getMediaServiceBinder());

                if (VERSION.SDK_INT >= VERSION_CODES.VANILLA_ICE_CREAM && !a.isCarActivity()) {
                        ViewCompat.setOnApplyWindowInsetsListener(toolBar, (v, insets) -> {
                                var bars = insets.getInsets(
                                                WindowInsetsCompat.Type.systemBars()
                                );
                                a.findViewById(R.id.main_activity).setPadding(bars.left, bars.top, bars.right,
                                                bars.bottom);
                                return WindowInsetsCompat.CONSUMED;
                        });
                }
        }

        @LayoutRes
        private int getLayout() {
                MainActivityPrefs prefs = getPrefs();
                return switch (prefs.getNavBarPosPref(this)) {
                        case NavBarView.POSITION_LEFT -> R.layout.main_activity_left;
                        case NavBarView.POSITION_RIGHT -> R.layout.main_activity_right;
                        default -> R.layout.main_activity;
                };
        }

        private static String[] getRequiredPermissions() {
                List<String> perms = new ArrayList<>();
                perms.add(permission.READ_EXTERNAL_STORAGE);
                if (VERSION.SDK_INT >= VERSION_CODES.P) {
                        perms.add(permission.FOREGROUND_SERVICE);
                }
                if (VERSION.SDK_INT >= VERSION_CODES.Q) {
                        perms.add(permission.ACCESS_MEDIA_LOCATION);
                        perms.add(permission.USE_FULL_SCREEN_INTENT);
                }
                if (VERSION.SDK_INT >= VERSION_CODES.TIRAMISU) {
                        perms.add(permission.USE_FULL_SCREEN_INTENT);
                        perms.add(permission.POST_NOTIFICATIONS);
                }
                if (VERSION.SDK_INT >= VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        perms.add(permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK);
                }
                return perms.toArray(new String[0]);
        }

        @Override
        public void onPreferenceChanged(PreferenceStore store, List<PreferenceStore.Pref<?>> prefs) {
                if (MainActivityPrefs.hasThemePref(this, prefs)) {
                        recreate();
                } else if (MainActivityPrefs.hasNavBarPosPref(this, prefs)) {
                        recreate();
                } else if (MainActivityPrefs.hasTextIconSizePref(this, prefs)) {
                        if (floatingButton != null) floatingButton.setScale(getPrefs().getTextIconSizePref(this));
                } else if (MainActivityPrefs.hasNavBarSizePref(this, prefs)) {
                        if (navBar != null) navBar.setSize(getPrefs().getNavBarSizePref(this));
                } else if (MainActivityPrefs.hasToolBarSizePref(this, prefs)) {
                        if (toolBar != null) toolBar.setSize(getPrefs().getToolBarSizePref(this));
                } else if (MainActivityPrefs.hasFullscreenPref(this, prefs)) {
                        setSystemUiVisibility();
                } else if (prefs.contains(CHANGE_BRIGHTNESS)) {
                        if (getPrefs().getChangeBrightnessPref()) {
                                if (!Settings.System.canWrite(getContext())) {
                                        Intent i = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS);
                                        i.setData(Uri.parse("package:" + getContext().getPackageName()));
                                        startActivity(i);
                                }
                        }
                } else if (prefs.contains(BRIGHTNESS)) {
                        if (isVideoMode()) setBrightness(getPrefs().getBrightnessPref());
                } else if (prefs.contains(VOICE_CONTROl_ENABLED)) {
                        if (!getPrefs().getVoiceControlEnabledPref()) {
                                getPrefs().applyBooleanPref(VOICE_CONTROl_FB, false);
                                // The wake word ("hey") is a part of the voice control: without it, it doesn't listen
                                wakeWordListener.stop();
                                return;
                        }
                        getAppActivity().checkPermissions(permission.RECORD_AUDIO).onCompletion((r, err) -> {
                                if ((err == null) && (r[0] == PERMISSION_GRANTED)) {
                                        wakeWordListener.tryStart();
                                        return;
                                }
                                if (err != null) Log.e(err, "Failed to request RECORD_AUDIO permission");
                                showAlert(getContext(), R.string.err_no_audio_record_perm);
                                getPrefs().applyBooleanPref(VOICE_CONTROl_FB, false);
                        });
                } else if (prefs.contains(VOICE_CONTROL_SUBST)) {
                        if (voiceCommandHandler != null) voiceCommandHandler.updateWordSubst();
                } else if (prefs.contains(CLOCK_POS)) {
                        getBody().getVideoView().setClockPos(getPrefs().getClockPosPref());
                } else if (prefs.contains(LOCALE)) {
                        recreate();
                }
        }

        /**
         * Lets the visible page see the Back key before the usual key handling. Return true to consume
         * the event.
         */
        public interface BackKeyInterceptor {
                boolean onBackKey(KeyEvent event);
        }

        private BackKeyInterceptor backKeyInterceptor;

        public void setBackKeyInterceptor(BackKeyInterceptor i) {
                backKeyInterceptor = i;
        }

        public void clearBackKeyInterceptor(BackKeyInterceptor i) {
                if (backKeyInterceptor == i) backKeyInterceptor = null;
        }

        private boolean interceptBack(int code, KeyEvent event) {
                BackKeyInterceptor i = backKeyInterceptor;
                return (code == KeyEvent.KEYCODE_BACK) && (i != null) && i.onBackKey(event);
        }

        @Override
        public boolean onKeyDown(int code, KeyEvent event, IntObjectFunction<KeyEvent, Boolean> next) {
                if (interceptBack(code, event)) return true;
                return handleKeyEvent(this, event, next);
        }

        @Override
        public boolean onKeyUp(int code, KeyEvent event, IntObjectFunction<KeyEvent, Boolean> next) {
                if (interceptBack(code, event)) return true;
                return handleKeyEvent(this, event, next);
        }

        @Override
        public boolean onKeyLongPress(int code, KeyEvent event,
                                                                                                                                IntObjectFunction<KeyEvent, Boolean> next) {
                if (interceptBack(code, event)) return true;
                return handleKeyEvent(this, event, next);
        }

        public HandlerExecutor getHandler() {
                return handler;
        }

        public Cancellable post(Runnable task) {
                return getHandler().submit(task);
        }

        public Cancellable postDelayed(Runnable task, long delay) {
                return getHandler().schedule(task, delay);
        }

        public Cancellable interruptPlayback() {
                MediaSessionCallback cb = getMediaSessionCallback();
                if (!cb.isPlaying()) return Cancellable.CANCELED;
                PlaybackStateCompat playbackState = cb.getPlaybackState();
                cb.onPause();
                return () -> {
                        PlaybackStateCompat state = cb.getPlaybackState();
                        if ((state.getState() == PlaybackStateCompat.STATE_PAUSED) &&
                                        ((state == playbackState) || (state.getPosition() != playbackState.getPosition()))) {
                                cb.onPlay();
                        }
                        return true;
                };
        }

        @Override
        protected FutureSupplier<Void> sendCrashReport(Throwable err) {
                return completedVoid();
        }

        static final class Prefs implements MainActivityPrefs {
                static final Prefs instance = new Prefs();
                private final List<ListenerRef<PreferenceStore.Listener>> listeners = new LinkedList<>();
                private final SharedPreferences prefs = FermataApplication.get().getDefaultSharedPreferences();

                private Prefs() {
                        App.get().getHandler().post(this::migratePrefs);
                }

                private void migratePrefs() {
                        // Rename old prefs
                        var oldTheme = Pref.i("THEME", THEME_DARK);
                        var oldScale = Pref.f("MEDIA_ITEM_SCALE", 1f);
                        var fbLongPress = Pref.i("FB_LONG_PRESS", 0);
                        var fbLongPressAA = Pref.i("FB_LONG_PRESS_AA", 0);
                        var showClock = Pref.b("SHOW_CLOCK", false);
                        var voiceCtrlM = Pref.b("VOICE_CONTROl_M", false);
                        var theme = getIntPref(oldTheme);
                        var scale = getFloatPref(oldScale);

                        if ((theme != THEME_DARK) || (scale != 1f)) {
                                try (PreferenceStore.Edit e = editPreferenceStore()) {
                                        if (theme != THEME_DARK) {
                                                e.setIntPref(THEME_MAIN, theme);
                                                if (AUTO) e.setIntPref(THEME_AA, theme);
                                                e.removePref(oldTheme);
                                        }
                                        if (scale != 1f) {
                                                e.setFloatPref(TEXT_ICON_SIZE, scale);
                                                if (AUTO) e.setFloatPref(TEXT_ICON_SIZE_AA, scale);
                                                e.removePref(oldScale);
                                        }
                                }
                        }

                        if ((getIntPref(fbLongPress) == 1) || (getIntPref(fbLongPressAA) == 1)) {
                                try (PreferenceStore.Edit e = editPreferenceStore()) {
                                        e.setBooleanPref(VOICE_CONTROl_ENABLED, true);
                                        e.setBooleanPref(VOICE_CONTROl_FB, true);
                                }
                        }

                        if (getBooleanPref(showClock)) {
                                try (PreferenceStore.Edit e = editPreferenceStore()) {
                                        e.removePref(showClock);
                                        e.setIntPref(CLOCK_POS, CLOCK_POS_RIGHT);
                                }
                        }

                        if (getBooleanPref(voiceCtrlM)) {
                                removePref(voiceCtrlM);
                                var kp = Key.getPrefs();
                                var o = Action.ACTIVATE_VOICE_CTRL.ordinal();
                                kp.applyIntPref(Key.M.getLongActionPref(), o);
                                kp.applyIntPref(Key.MENU.getLongActionPref(), o);
                        }
                }

                @NonNull
                @Override
                public SharedPreferences getSharedPreferences() {
                        return prefs;
                }

                @Override
                public Collection<ListenerRef<Listener>> getBroadcastEventListeners() {
                        return listeners;
                }
        }

        /**
         * Listens to what is said and shows the "listening" pill. The playback is paused for the whole
         * listening and goes on again when the listening is over, unless it was paused or stopped on
         * purpose. Either completes the promise with a single utterance, or goes on listening, command
         * after command, the way the numbered grid does.
         */
        private final class SpeechListener implements RecognitionListener {
                /** How long to keep listening for the first words before giving up. */
                private static final long LISTEN_MS = 10000;
                /**
                 * Gives up when the recognition fails this many times in a row; a pause between the
                 * words isn't counted. The same as in the numbered grid.
                 */
                private static final int MAX_ERRORS = 8;
                /** How the pill says that the listening goes on, and how it is ended. */
                private static final String LISTENING_HINT = "Listening, say \"stop listening\" to end";
                /** How long what was said can be read in the pill before the hint how to end comes back. */
                private static final long HINT_MS = 2000;
                private final Promise<List<String>> promise;
                /**
                 * Runs what was said, command after command, as long as the listening goes on; null to
                 * listen for a single utterance, which is what the promise is completed with.
                 */
                private final Consumer<List<String>> onCommand;
                /**
                 * True if what is said is to be run by the tab shown at the moment, when it has a voice
                 * control of its own (see {@link #runCommand}): the commands follow the tab, and the voice
                 * control works on every tab, no matter which one it was started on. It's set also when a
                 * command of the app shows such a tab (see {@link #runVoiceCommand}).
                 */
                private boolean followTab;
                private final boolean textInput;
                /** A command said together with the wake word ("hey play"): it runs as soon as the microphone is up. */
                private String firstCmd;
                private final SpeechRecognizer recognizer;
                private final MaterialTextView text;
                /**
                 * Just a marker that the playback was paused for the listening: the paused state itself is
                 * published a moment after {@code onPause()} and is a new object every time, so neither its
                 * identity nor its position can be relied upon when the playback is to be started again.
                 */
                private PlaybackStateCompat playbackState;
                /** What was playing when the listening started: only this is started again at the end. */
                private PlayableItem playbackItem;
                private Intent intent;
                private long startTime;
                private boolean menuShown;
                /** The listening is over: nothing starts it again. */
                private boolean stopping;
                private View banner;
                private int errors;
                private int restarts;
                /** Counts what was shown in the pill, so that the hint to come back doesn't replace it. */
                private int shown;

                private SpeechListener(Promise<List<String>> promise, boolean textInput) {
                        this(promise, textInput, null, null, false);
                }

                private SpeechListener(Promise<List<String>> promise, boolean textInput,
                                                                Consumer<List<String>> onCommand) {
                        this(promise, textInput, onCommand, null, false);
                }

                private SpeechListener(Promise<List<String>> promise, boolean textInput,
                                                                Consumer<List<String>> onCommand, @Nullable String firstCmd,
                                                                boolean followTab) {
                        this.promise = promise;
                        this.textInput = textInput;
                        this.onCommand = onCommand;
                        this.firstCmd = firstCmd;
                        this.followTab = followTab;
                        recognizer = SpeechRecognizer.createSpeechRecognizer(getContext());
                        recognizer.setRecognitionListener(this);
                        text = new MaterialTextView(getContext());
                }

                /** True if it goes on listening for the next command after what was said. */
                boolean keepsListening() {
                        return (onCommand != null);
                }

                /**
                 * What is said from now on goes to the tab shown at the moment (see {@link #runCommand}).
                 */
                void followActiveTab() {
                        followTab = true;
                }

                /**
                 * Hands what was said to the tab shown now, when it runs the voice control of its own (the
                 * web pages): the commands follow the tab, so that they work on every one of them, no
                 * matter where the voice control was started. When such a tab isn't ready yet (its page
                 * is still loading), what was said is repeated to it, instead of being run by the tab the
                 * control was started on. What a tab without the voice control of its own doesn't claim
                 * goes to the commands of the app.
                 */
                private void runCommand(List<String> r) {
                        if (followTab && (r != null) && !r.isEmpty() && !r.get(0).isBlank()) {
                                ActivityFragment f = getActiveFragment();
                                if (f instanceof MainActivityFragment mf) {
                                        if (mf.runVoiceText(r.get(0))) return;
                                        // The tab runs its own voice control but isn't ready yet: what was said
                                        // waits for it, it isn't run on the tab the control was started on
                                        if (mf.hasVoiceAssistant()) {
                                                deliverVoiceCommand(mf, r, 0);
                                                return;
                                        }
                                }
                                // The tab shown doesn't run a voice control of its own: the command of the app
                                // runs it, the same as if the control was started on this tab
                                runVoiceCommand(r.get(0), this);
                                return;
                        }
                        if (onCommand != null) onCommand.accept(r);
                }

                /** Repeats what was said to the tab, until its voice control is up to run it. */
                private void deliverVoiceCommand(MainActivityFragment mf, List<String> r, int attempt) {
                        if ((speechListener != this) || (attempt >= 80)) {
                                Log.e("Failed to hand the command over to the tab: ", r.get(0));
                                return;
                        }
                        if ((getActiveFragment() == mf) && mf.runVoiceText(r.get(0))) return;
                        postDelayed(() -> deliverVoiceCommand(mf, r, attempt + 1), 100);
                }

                void start(Intent i) {
                        var cb = getMediaSessionCallback();
                        if (cb.isPlaying()) {
                                var eng = cb.getEngine();
                                if ((eng != null) && eng.canPause()) {
                                        // The state is taken before the pause: it's only a marker of it (see
                                        // playbackState), and the item is what gets started again at the end
                                        playbackState = cb.getPlaybackState();
                                        playbackItem = cb.getCurrentItem();
                                        cb.onPause();
                                } else {
                                        playbackState = null;
                                        playbackItem = null;
                                }
                        } else {
                                playbackState = null;
                                playbackItem = null;
                        }
                        intent = i;
                        startTime = SystemClock.uptimeMillis();
                        recognizer.startListening(i);
                }

                void destroy() {
                        removeBanner();
                        resumePlayback();
                        recognizer.destroy();
                        if (promise != null) promise.cancel();
                        if (speechListener == this) speechListener = null;
                        // The microphone is free: the wake word ("hey") listens again
                        wakeWordListener.tryStart();
                }

                /**
                 * Starts again the playback that was paused for the listening, when the listening is over -
                 * unless it was paused or stopped on purpose ("pause", "stop"), or something else was
                 * started meanwhile (e.g. by a command): what is playing now is left as it is.
                 */
                private void resumePlayback() {
                        MediaSessionCallback cb = getMediaSessionCallback();
                        PlaybackStateCompat state = cb.getPlaybackState();
                        if ((playbackState != null) &&
                                        (state.getState() == PlaybackStateCompat.STATE_PAUSED) &&
                                        (cb.getCurrentItem() == playbackItem)) {
                                cb.onPlay();
                        }
                        playbackState = null;
                        playbackItem = null;
                }

                /** After "pause" or "stop": the playback stays as it is when the listening is over. */
                void keepPaused() {
                        playbackState = null;
                        playbackItem = null;
                }

                /**
                 * Ends the listening a moment later, after what was said has been read: the way out
                 * ("stop listening") and "play", which starts the playback again.
                 */
                void finishSoon() {
                        if (stopping) return; // already ending
                        stopping = true;
                        postDelayed(this::closeBanner, 1000);
                }

                /** Shows the text in the listening pill. */
                void show(String s) {
                        shown++;
                        text.setText(s);
                }

                @Override
                public void onReadyForSpeech(Bundle params) {
                        if (menuShown) return; // listening was restarted, the menu is still there
                        menuShown = true;
                        showBanner();
                        // A command said together with the wake word ("hey play") runs as soon as the
                        // microphone is up: the same as if it was said right now
                        if ((firstCmd != null) && !firstCmd.isBlank()) {
                                String cmd = firstCmd;
                                firstCmd = null;
                                runVoiceCommand(cmd, this);
                        }
                }

                /** A small "listening" pill in the bottom left corner. */
                private void showBanner() {
                        if (!(getAppActivity().getWindow().getDecorView() instanceof ViewGroup root)) return;
                        Context ctx = getContext();
                        int pad = toIntPx(ctx, 6);
                        int icon = toIntPx(ctx, 18);
                        LinearLayoutCompat layout = new LinearLayoutCompat(ctx);
                        layout.setOrientation(LinearLayoutCompat.HORIZONTAL);
                        layout.setGravity(Gravity.CENTER_VERTICAL);
                        layout.setPadding(pad, pad, pad, pad);
                        layout.setElevation(toIntPx(ctx, 16));
                        GradientDrawable bg = new GradientDrawable();
                        bg.setColor(0xCC000000);
                        bg.setCornerRadius(icon);
                        layout.setBackground(bg);
                        // Consumes touches, so that nothing underneath gets tapped
                        layout.setClickable(true);
                        AppCompatImageView img = new AppCompatImageView(ctx);
                        img.setImageResource(R.drawable.record_voice);
                        img.setImageTintList(ColorStateList.valueOf(0xFFFF6700));
                        layout.addView(img, new LinearLayoutCompat.LayoutParams(icon, icon));
                        // Says how to end the listening that goes on
                        text.setText(keepsListening() ? LISTENING_HINT : "Listening");
                        text.setTextColor(0xFFFFFFFF);
                        text.setTextSize(12);
                        text.setSingleLine(true);
                        text.setEllipsize(TextUtils.TruncateAt.START);
                        text.setMaxWidth(getResources().getDisplayMetrics().widthPixels / 3);
                        text.setPadding(pad, 0, 0, 0);
                        layout.addView(text);

                        if (textInput) {
                                AppCompatImageView kb = new AppCompatImageView(ctx);
                                kb.setImageResource(R.drawable.keyboard);
                                kb.setImageTintList(ColorStateList.valueOf(0xFFFFFFFF));
                                LinearLayoutCompat.LayoutParams lp = new LinearLayoutCompat.LayoutParams(icon, icon);
                                lp.setMarginStart(pad);
                                layout.addView(kb, lp);
                                layout.setOnClickListener(v -> {
                                        promise.completeExceptionally(new OperationCanceledException());
                                        closeBanner();
                                });
                        }

                        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT,
                                        Gravity.BOTTOM | Gravity.START);
                        lp.setMargins(pad, pad, pad, pad);
                        root.addView(layout, lp);
                        banner = layout;
                        tapOnceLaidOut(img);
                }

                private void closeBanner() {
                        destroy();
                }

                private void removeBanner() {
                        if ((banner != null) && (banner.getParent() instanceof ViewGroup p)) p.removeView(banner);
                        banner = null;
                }

                /**
                 * Performs an invisible tap at the centre of the mic icon as soon as it has been laid out.
                 * It is a real touch event (DOWN + UP) sent through the window, so it does exactly what a
                 * finger tap on the icon would do. Nothing is drawn.
                 */
                private void tapOnceLaidOut(View target) {
                        target.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
                                @Override
                                public void onGlobalLayout() {
                                        if (!target.isAttachedToWindow() || (target.getWidth() == 0) || (target.getHeight() == 0)) return;
                                        target.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                                        target.post(() -> tapAtCenter(target));
                                }
                        });
                }

                private void tapAtCenter(View target) {
                        if ((speechListener != this) || !target.isAttachedToWindow()) return;
                        int[] loc = new int[2];
                        target.getLocationInWindow(loc);
                        float x = loc[0] + target.getWidth() / 2f;
                        float y = loc[1] + target.getHeight() / 2f;
                        View decor = getAppActivity().getWindow().getDecorView();
                        long down = SystemClock.uptimeMillis();
                        MotionEvent d = MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0);
                        d.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                        decor.dispatchTouchEvent(d);
                        d.recycle();
                        postDelayed(() -> {
                                long up = SystemClock.uptimeMillis();
                                MotionEvent u = MotionEvent.obtain(down, up, MotionEvent.ACTION_UP, x, y, 0);
                                u.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                                decor.dispatchTouchEvent(u);
                                u.recycle();
                        }, 50);
                }

                @Override
                public void onResults(Bundle b) {
                        if (speechListener != this) return;
                        List<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                        if (!textInput && (r != null) && GridOverlay.isOpenCommand(r)) {
                                var lang = intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE);
                                destroy(); // also cancels the promise
                                openGrid(r, lang);
                                return;
                        }
                        if ((r != null) && !r.isEmpty()) {
                                shown++;
                                text.setText(r.get(0));
                        }

                        if (onCommand != null) {
                                errors = 0;
                                // The way out, the same as from the numbered grid
                                if (voiceHandler().isStopListening(r)) {
                                        finishSoon();
                                        return;
                                }
                                runCommand(r);
                                // The listening goes on for the next command, as the numbered grid does. The
                                // playback that was paused for the listening stays paused for the whole
                                // listening: it goes on again when the voice control is over. A command may
                                // have ended it.
                                if (speechListener == this) {
                                        listen(150);
                                        // What was said could be read; the pill says again how to end
                                        int s = shown;
                                        postDelayed(() -> {
                                                if ((speechListener == this) && (s == shown)) text.setText(LISTENING_HINT);
                                        }, HINT_MS);
                                }
                                return;
                        }

                        postDelayed(this::closeBanner, 1000);
                        promise.complete(r);
                }

                @Override
                public void onPartialResults(Bundle b) {
                        List<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                        if ((r != null) && !r.isEmpty()) {
                                shown++;
                                text.setText(r.get(0));
                        }
                }

                @Override
                public void onError(int error) {
                        if (speechListener != this) return;
                        // The recognizer gives up after a few seconds of silence
                        boolean silence = (error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) ||
                                        (error == SpeechRecognizer.ERROR_NO_MATCH);

                        if (keepsListening()) {
                                // The listening goes on through the silence, as the numbered grid does, and
                                // ends when the recognition keeps failing
                                if (stopping) return;
                                if ((error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) ) {
                                        fail(error);
                                        return;
                                }
                                listen(silence ? 150 : (++errors > MAX_ERRORS) ? 5000 : 800);
                                return;
                        }

                        // Keep listening for the first words until LISTEN_MS has passed
                        if (silence && (intent != null) &&
                                        (SystemClock.uptimeMillis() - startTime < LISTEN_MS - 500)) {
                                listen(150);
                                return;
                        }
                        fail(error);
                }

                private void fail(int error) {
                        String msg = "Speech recognition failed with error code " + error;
                        Log.e(msg);
                        if (promise != null) promise.completeExceptionally(new IOException(msg));
                        destroy();

                        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                                showAlert(getContext(), R.string.err_no_audio_record_perm);
                        }
                }

                /**
                 * Starts the listening again after a command, a pause or an error. Only the restart asked
                 * for last takes place.
                 */
                private void listen(long delay) {
                        int restart = ++restarts;
                        postDelayed(() -> {
                                if ((speechListener != this) || stopping || (restart != restarts)) return;
                                try {
                                        recognizer.cancel();
                                        recognizer.startListening(intent);
                                } catch (Exception ex) {
                                        Log.e(ex, "Failed to restart speech recognition");
                                        if (promise != null) promise.completeExceptionally(ex);
                                        destroy();
                                }
                        }, delay);
                }

                @Override
                public void onBeginningOfSpeech() {
                }

                @Override
                public void onRmsChanged(float rmsdB) {
                }

                @Override
                public void onBufferReceived(byte[] buffer) {
                }

                @Override
                public void onEndOfSpeech() {
                }

                @Override
                public void onEvent(int eventType, Bundle params) {
                }
        }

        /**
         * The command said after the wake word ("hey play") runs as the first command of the voice
         * control that the wake word starts.
         */
        private void wakeCommand(String cmd) {
                ActivityFragment f = getActiveFragment();
                if ((f instanceof MainActivityFragment mf) && mf.hasVoiceAssistant() &&
                                mf.startVoiceAssistant()) {
                        // A tab with the voice control of its own (the web pages): what was said after the
                        // wake word is handed over to it, the way it is after "go to the YouTube tab and ..."
                        deliverWakeCommand(mf, cmd, 0);
                        return;
                }
                startSpeechRecognizer(null, false, q -> {
                        SpeechListener l = speechListener;
                        if (l == null) return;
                        runVoiceCommand(q.get(0), l);
                }, cmd);
        }

        /** Waits until the voice control of the tab is up, then gives it the command said after the wake word. */
        private void deliverWakeCommand(MainActivityFragment f, String cmd, int attempt) {
                if (attempt >= 80) {
                        Log.e("Failed to deliver the command said after the wake word: ", cmd);
                        return;
                }
                if ((getActiveFragment() == f) && f.runVoiceText(cmd)) {
                        // What was asked to play is playing: the listening is over after it, the same as
                        // after a "play" said to the listening voice control
                        if (voiceHandler().isPlay(cmd)) finishVoiceControlSoon(0);
                        return;
                }
                postDelayed(() -> deliverWakeCommand(f, cmd, attempt + 1), 100);
        }

        /** Ends the listening after what was asked to play has started, as soon as the listening is up. */
        private void finishVoiceControlSoon(int attempt) {
                SpeechListener l = speechListener;
                if ((l != null) && l.keepsListening()) {
                        l.keepPaused();
                        return;
                }
                if (attempt < 20) postDelayed(() -> finishVoiceControlSoon(attempt + 1), 100);
        }

        /**
         * The wake word listener: while the voice control is off, it keeps an ear out for "hey" and
         * starts the voice control when it hears it. It takes no commands by itself, so it listens
         * while something is playing as well - what is heard is only ever the wake word, or the wake
         * word with a command after it ("hey play"), which runs as the first command of the voice
         * control. It listens only while the screen is shown: it starts with the activity and stops
         * when it's left, when the voice control or the numbered grid takes the microphone, and when
         * the voice control is switched off in the settings.
         */
        private final class WakeWordListener implements RecognitionListener {
                /** How many real errors in a row before the listener rests for a while. */
                private static final int MAX_ERRORS = 8;
                /** How long the listener rests when the recognition keeps failing. */
                private static final long REST_MS = 10000;
                /** The word that starts the voice control; "hey fermata" is taken as well. */
                private static final String WAKE = "hey";
                private SpeechRecognizer recognizer;
                private Intent intent;
                /** True while the screen is shown: the wake word may be listened for. */
                private boolean resumed;
                /** True while the listening for the wake word is wanted (it may wait for the microphone). */
                private boolean running;
                private int errors;
                /** Counts the starts of the listening, so that only the last asked for takes place. */
                private int starts;

                boolean isRunning() {
                        return running;
                }

                /** The screen is shown again: the wake word may be listened for. */
                void resume() {
                        resumed = true;
                        tryStart();
                }

                /** The screen is left: the microphone is released. */
                void pause() {
                        resumed = false;
                        stop();
                }

                /** Stops the listening for the wake word. */
                void stop() {
                        starts++; // cancels a start of the listening that hasn't happened yet
                        running = false;
                        if (recognizer != null) {
                                recognizer.destroy();
                                recognizer = null;
                                intent = null;
                        }
                }

                /** Starts the listening for the wake word, if the voice control is off and it may run. */
                void tryStart() {
                        if (!resumed || running || (speechListener != null) || (gridOverlay != null) ||
                                        !getPrefs().getVoiceControlEnabledPref() ||
                                        (isCarActivity() && !isCarActivityNotMirror()) ||
                                        (!isCarActivityNotMirror() && (ContextCompat.checkSelfPermission(
                                                        getContext(), Manifest.permission.RECORD_AUDIO)
                                                        != PERMISSION_GRANTED))) {
                                return;
                        }
                        startListening(150);
                }

                /** Restarts the listening a moment later; only the start asked for last takes place. */
                private void startListening(long delay) {
                        int start = ++starts;
                        running = true;
                        postDelayed(() -> {
                                if (!running || (start != starts)) return;
                                if ((speechListener != null) || (gridOverlay != null)) {
                                        // The voice control or the numbered grid has the microphone: it will be
                                        // free again when they are over
                                        startListening(500);
                                        return;
                                }
                                try {
                                        if (recognizer == null) {
                                                recognizer = SpeechRecognizer.createSpeechRecognizer(getContext());
                                                recognizer.setRecognitionListener(this);
                                                intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                                                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE,
                                                                getPrefs().getVoiceControlLang(MainActivityDelegate.this));
                                                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                                                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                                                // The wake word is one or two words: a second of silence ends it
                                                intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                                                                1000L);
                                                intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                                                                1000L);
                                        }
                                        recognizer.cancel();
                                        recognizer.startListening(intent);
                                } catch (Exception ex) {
                                        Log.e(ex, "Failed to listen for the wake word");
                                        stop();
                                }
                        }, delay);
                }

                @Override
                public void onResults(Bundle b) {
                        if (!running || (speechListener != null)) return;
                        List<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                        if (r != null) {
                                for (String s : r) {
                                        if (heard(s)) return;
                                }
                        }
                        errors = 0;
                        startListening(150);
                }

                @Override
                public void onPartialResults(Bundle b) {
                        // The wake word is taken when what was said is complete, so that a command after
                        // it ("hey play") is heard as a whole
                }

                /** True if what was said is the wake word: the voice control has been started. */
                private boolean heard(String spoken) {
                        if (!running || (speechListener != null)) return false;
                        String c = cleanWake(spoken);
                        String rest = null;

                        if (c.equals(WAKE) || c.equals(WAKE + " fermata")) {
                                // just the wake word
                        } else if (c.startsWith(WAKE + " ")) {
                                rest = c.substring(WAKE.length() + 1).trim();
                                if (rest.equals("fermata")) {
                                        rest = null; // "hey fermata play" is not taken, but "hey fermata" is
                                } else if (rest.isEmpty()) {
                                        rest = null;
                                } else {
                                        // What follows the wake word must be a command of the app ("hey play",
                                        // "hey pause", "hey play favorites"): anything else - what a video or a
                                        // song says, for instance - is not for us, and the listening goes on
                                        VoiceCommandHandler h = voiceHandler();
                                        if (h.isStopListening(rest) || !isWakeCommand(rest, h)) return false;
                                }
                        } else {
                                return false;
                        }

                        Log.d("Wake word: ", spoken);
                        stop();
                        if (rest == null) startVoiceAssistant();
                        else wakeCommand(rest);
                        return true;
                }

                /** True if the voice control runs what was said right away ("play", "pause", "play favorites"). */
                private boolean isWakeCommand(String rest, VoiceCommandHandler h) {
                        return h.isPlay(rest) || h.isPauseOrStop(rest) || h.isGlobalVoiceCommand(rest);
                }

                /** Lower case, without the punctuation, with the words apart: "Hey, play!" -> "hey play". */
                private static String cleanWake(String spoken) {
                        if (spoken == null) return "";
                        return spoken.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd}]+", " ").trim();
                }

                @Override
                public void onError(int error) {
                        if (!running || (speechListener != null)) return;
                        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                                Log.e("The wake word cannot listen: no audio record permission");
                                stop();
                                return;
                        }
                        // The listening goes on through the silence and the failures, resting for a while
                        // when the recognition keeps failing
                        boolean silence = (error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) ||
                                        (error == SpeechRecognizer.ERROR_NO_MATCH);
                        if (silence) {
                                errors = 0;
                                startListening(150);
                        } else if (++errors > MAX_ERRORS) {
                                errors = 0;
                                startListening(REST_MS);
                        } else {
                                startListening(800);
                        }
                }

                @Override
                public void onReadyForSpeech(Bundle params) {
                }

                @Override
                public void onBeginningOfSpeech() {
                }

                @Override
                public void onRmsChanged(float rmsdB) {
                }

                @Override
                public void onBufferReceived(byte[] buffer) {
                }

                @Override
                public void onEndOfSpeech() {
                }

                @Override
                public void onEvent(int eventType, Bundle params) {
                }
        }
}
