package me.aap.fermata.ai;

import android.app.AlertDialog;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

import androidx.annotation.NonNull;

import me.aap.fermata.R;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceSet;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.ui.activity.ActivityDelegate;

/**
 * AI settings + memory controls. The same preferences are contributed twice:
 * as a proper settings page (via {@link #contribute}) in the app Settings and as quick
 * dialogs from the assistant screen. No secrets are hardcoded - the cloud key is a user
 * preference stored in the app's private storage.
 *
 * @author Fermata AI assistant
 */
public final class AssistantSettings implements AssistantPrefs {

	private AssistantSettings() {
	}

	// ------------------------------------------------------------------ PreferenceSet

	/** Adds the AI assistant sub-page to the app settings. */
	public static void contribute(@NonNull PreferenceSet set, @NonNull PreferenceStore store) {
		PreferenceSet ai = set.subSet(o -> o.title = R.string.assistant_title);

		ai.addBooleanPref(o -> {
			o.store = store;
			o.pref = ASSISTANT_ENABLED;
			o.title = R.string.assistant_enable;
			o.subtitle = R.string.assistant_enable_sub;
		});
		ai.addBooleanPref(o -> {
			o.store = store;
			o.pref = TTS_ENABLED;
			o.title = R.string.assistant_tts;
			o.subtitle = R.string.assistant_tts_sub;
		});
		ai.addBooleanPref(o -> {
			o.store = store;
			o.pref = LEARNING_ENABLED;
			o.title = R.string.assistant_learning;
			o.subtitle = R.string.assistant_learning_sub;
		});
		ai.addBooleanPref(o -> {
			o.store = store;
			o.pref = CONTEXT_ENABLED;
			o.title = R.string.assistant_context;
			o.subtitle = R.string.assistant_context_sub;
		});
		ai.addIntPref(o -> {
			o.store = store;
			o.pref = SESSION_MINUTES;
			o.title = R.string.assistant_session;
			o.seekMin = 0;
			o.seekMax = 240;
			o.seekScale = 5;
		});
		ai.addIntPref(o -> {
			o.store = store;
			o.pref = TRIP_MINUTES;
			o.title = R.string.assistant_trip;
			o.seekMin = 0;
			o.seekMax = 600;
			o.seekScale = 5;
		});

		PreferenceSet cloud = ai.subSet(o -> o.title = R.string.assistant_cloud);
		cloud.addBooleanPref(o -> {
			o.store = store;
			o.pref = CLOUD_ENABLED;
			o.title = R.string.assistant_cloud_enable;
			o.subtitle = R.string.assistant_cloud_enable_sub;
		});
		cloud.addStringPref(o -> {
			o.store = store;
			o.pref = CLOUD_URL;
			o.title = R.string.assistant_cloud_url;
			o.stringHint = "https://api.openai.com/v1/chat/completions";
		});
		cloud.addStringPref(o -> {
			o.store = store;
			o.pref = CLOUD_KEY;
			o.title = R.string.assistant_cloud_key;
			o.stringHint = "sk-...";
			o.csubtitle = "Stored privately on this device only.";
		});
		cloud.addStringPref(o -> {
			o.store = store;
			o.pref = CLOUD_MODEL;
			o.title = R.string.assistant_cloud_model;
			o.stringHint = "gpt-4o-mini";
		});
		cloud.addIntPref(o -> {
			o.store = store;
			o.pref = CLOUD_TIMEOUT;
			o.title = R.string.assistant_cloud_timeout;
			o.seekMin = 2;
			o.seekMax = 60;
			o.seekScale = 1;
		});
	}

	// ------------------------------------------------------------------ quick dialogs

	/** Opens the compact AI settings dialog from the assistant screen. */
	public static void showSettings(Context ctx) {
		ActivityDelegate ad = ActivityDelegate.get(ctx);
		if (ad instanceof me.aap.fermata.ui.activity.MainActivityDelegate a && a.isCarActivity()) {
			// Safety first: no layered settings dialogs while driving
			android.widget.Toast.makeText(ctx,
					R.string.assistant_settings_car_hint, android.widget.Toast.LENGTH_LONG).show();
			return;
		}

		PreferenceStore store = me.aap.fermata.FermataApplication.get().getPreferenceStore();
		LinearLayout box = new LinearLayout(ctx);
		box.setOrientation(LinearLayout.VERTICAL);
		int pad = (int) (ctx.getResources().getDisplayMetrics().density * 20);
		box.setPadding(pad, pad / 2, pad, 0);

		addSwitch(ctx, box, R.string.assistant_enable, store.getBooleanPref(ASSISTANT_ENABLED),
				v -> store.applyBooleanPref(ASSISTANT_ENABLED, ((android.widget.Switch) v).isChecked()));
		addSwitch(ctx, box, R.string.assistant_tts, store.getBooleanPref(TTS_ENABLED),
				v -> store.applyBooleanPref(TTS_ENABLED, ((android.widget.Switch) v).isChecked()));
		addSwitch(ctx, box, R.string.assistant_learning, store.getBooleanPref(LEARNING_ENABLED),
				v -> store.applyBooleanPref(LEARNING_ENABLED, ((android.widget.Switch) v).isChecked()));
		addSwitch(ctx, box, R.string.assistant_context, store.getBooleanPref(CONTEXT_ENABLED),
				v -> store.applyBooleanPref(CONTEXT_ENABLED, ((android.widget.Switch) v).isChecked()));
		addSwitch(ctx, box, R.string.assistant_cloud_enable, store.getBooleanPref(CLOUD_ENABLED),
				v -> store.applyBooleanPref(CLOUD_ENABLED, ((android.widget.Switch) v).isChecked()));
		addEdit(ctx, box, R.string.assistant_cloud_url, store.getStringPref(CLOUD_URL),
				t -> store.applyStringPref(CLOUD_URL, t));
		addEdit(ctx, box, R.string.assistant_cloud_key, store.getStringPref(CLOUD_KEY),
				t -> store.applyStringPref(CLOUD_KEY, t));
		addEdit(ctx, box, R.string.assistant_cloud_model, store.getStringPref(CLOUD_MODEL),
				t -> store.applyStringPref(CLOUD_MODEL, t));

		ScrollView sv = new ScrollView(ctx);
		sv.addView(box);

		new AlertDialog.Builder(ctx)
				.setTitle(R.string.assistant_settings)
				.setView(sv)
				.setPositiveButton(android.R.string.ok, (d, w) -> {
					box.clearFocus(); // fields are saved when they lose focus
					if (ad instanceof me.aap.fermata.ui.activity.MainActivityDelegate a) {
						AssistantManager.obtain(a).configureCloudProvider();
					}
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	/** Opens the memory dialog: what the assistant remembers, with per-entry deletion. */
	public static void showMemoryDialog(Context ctx, AssistantManager assistant) {
		AiMemory memory = assistant.getMemory();
		List<AiMemory.Entry> entries = memory.all();

		LinearLayout box = new LinearLayout(ctx);
		box.setOrientation(LinearLayout.VERTICAL);
		int pad = (int) (ctx.getResources().getDisplayMetrics().density * 20);
		box.setPadding(pad, pad / 2, pad, 0);

		TextView head = new TextView(ctx);
		head.setText(ctx.getString(R.string.assistant_memory_count, entries.size()));
		head.setTextSize(14);
		box.addView(head);

		if (entries.isEmpty()) {
			TextView empty = new TextView(ctx);
			empty.setText(R.string.assistant_memory_empty);
			empty.setPadding(0, pad / 2, 0, 0);
			box.addView(empty);
		} else {
			ScrollView sv = new ScrollView(ctx);
			LinearLayout list = new LinearLayout(ctx);
			list.setOrientation(LinearLayout.VERTICAL);
			for (AiMemory.Entry e : entries) {
				LinearLayout row = new LinearLayout(ctx);
				row.setOrientation(LinearLayout.HORIZONTAL);
				row.setGravity(android.view.Gravity.CENTER_VERTICAL);
				TextView label = new TextView(ctx);
				label.setText(String.format(Locale.US, "%s - %s (%d%%)",
						e.display, e.kind.name().toLowerCase(Locale.US),
						Math.round(e.confidence * 100)));
				label.setTextSize(14);
				label.setLayoutParams(new LinearLayout.LayoutParams(0,
						ViewGroup.LayoutParams.WRAP_CONTENT, 1));
				row.addView(label);
				TextView del = new TextView(ctx);
				del.setText(R.string.assistant_memory_delete);
				del.setTextSize(14);
				del.setPadding(pad / 2, 8, 0, 8);
				del.setClickable(true);
				del.setOnClickListener(v -> {
					memory.forget(e.key);
					showMemoryDialog(ctx, assistant); // refresh
				});
				row.addView(del);
				list.addView(row);
			}
			sv.addView(list);
			box.addView(sv);
		}

		TextView clear = new TextView(ctx);
		clear.setText(R.string.assistant_memory_clear);
		clear.setTextSize(14);
		clear.setPadding(0, pad / 2, 0, 0);
		clear.setClickable(true);
		clear.setOnClickListener(v -> {
			memory.clear(true);
			assistant.clearConversation();
			android.widget.Toast.makeText(ctx, R.string.assistant_memory_cleared,
					android.widget.Toast.LENGTH_SHORT).show();
		});
		box.addView(clear);

		ScrollView wrap = new ScrollView(ctx);
		wrap.addView(box);

		new AlertDialog.Builder(ctx)
				.setTitle(R.string.assistant_memory)
				.setView(wrap)
				.setPositiveButton(android.R.string.ok, null)
				.show();
	}

	// ------------------------------------------------------------------ widgets

	private static void addSwitch(Context ctx, LinearLayout box, int title, boolean checked,
																java.util.function.Consumer<View> onChange) {
		android.widget.Switch sw = new android.widget.Switch(ctx);
		sw.setText(title);
		sw.setChecked(checked);
		sw.setPadding(0, 12, 0, 12);
		sw.setOnClickListener(onChange::accept);
		box.addView(sw);
	}

	private static void addEdit(Context ctx, LinearLayout box, int title, String value,
															java.util.function.Consumer<String> onSave) {
		TextView t = new TextView(ctx);
		t.setText(title);
		t.setTextSize(13);
		t.setPadding(0, 12, 0, 4);
		box.addView(t);
		EditText e = new EditText(ctx);
		e.setText(value);
		e.setTextSize(14);
		e.setSingleLine(true);
		e.setOnFocusChangeListener((v, focus) -> {
			if (!focus) onSave.accept(e.getText().toString().trim());
		});
		box.addView(e);
	}
}
