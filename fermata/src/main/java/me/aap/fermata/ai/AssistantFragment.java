package me.aap.fermata.ai;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.floatingactionbutton.FloatingActionButton;

import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.fragment.MainActivityFragment;
import me.aap.utils.log.Log;

/**
 * The dedicated AI assistant screen: conversation history, animated waveform, microphone,
 * typed input (hidden while driving), suggested commands, memory controls and settings.
 * Follows the active Fermata theme and stays voice-first in the car.
 *
 * @author Fermata AI assistant
 */
public class AssistantFragment extends MainActivityFragment implements AssistantManager.Listener {

	private AssistantManager assistant;
	private MessageAdapter adapter;
	private WaveformView waveform;
	private RecyclerView history;
	private EditText input;
	private View inputRow;
	private FloatingActionButton mic;

	@Override
	public int getFragmentId() {
		return R.id.assistant_fragment;
	}

	@Override
	public CharSequence getTitle() {
		return getContext().getString(R.string.assistant_title);
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
													 @Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.assistant_fragment, container, false);
	}

	@Override
	public void onViewCreated(@NonNull View v, @Nullable Bundle state) {
		super.onViewCreated(v, state);
		MainActivityDelegate.getActivityDelegate(getContext()).onSuccess(a -> {
			assistant = AssistantManager.obtain(a);
			adapter = new MessageAdapter();
			waveform = v.findViewById(R.id.assistant_waveform);
			history = v.findViewById(R.id.assistant_history);
			input = v.findViewById(R.id.assistant_input);
			inputRow = v.findViewById(R.id.assistant_input_row);
			mic = v.findViewById(R.id.assistant_mic);

			LinearLayoutManager lm = new LinearLayoutManager(getContext());
			lm.setStackFromEnd(true);
			history.setLayoutManager(lm);
			history.setAdapter(adapter);

			mic.setOnClickListener(b -> assistant.startListening());
			waveform.setActive(false);

			// Voice-first: no free text input in the driving interface
			if (a.isCarActivity()) {
				inputRow.setVisibility(View.GONE);
			} else {
				ImageView send = v.findViewById(R.id.assistant_send);
				send.setOnClickListener(b -> sendInput());
				input.setOnEditorActionListener((tv, action, event) -> {
					sendInput();
					return true;
				});
			}

			// Suggested commands
			LinearLayout row = v.findViewById(R.id.assistant_suggestion_row);
			row.removeAllViews();
			for (String s : assistant.getSuggestions()) {
				TextView chip = makeChip(row, s);
				chip.setOnClickListener(b -> assistant.processText(s, false));
				row.addView(chip);
			}

			// Memory controls
			v.findViewById(R.id.assistant_memory).setOnClickListener(b -> showMemoryDialog());
			// AI settings
			v.findViewById(R.id.assistant_settings)
					.setOnClickListener(b -> AssistantSettings.showSettings(getContext()));

			assistant.addListener(this);
			adapter.setMessages(assistant.getMessages());
			scrollToBottom();
			Log.d("Assistant fragment created");
		});
	}

	private TextView makeChip(LinearLayout row, String text) {
		TextView chip = new TextView(getContext());
		chip.setText(text);
		chip.setTextSize(14);
		chip.setBackgroundResource(R.drawable.assistant_chip_bg);
		chip.setPadding(24, 12, 24, 12);
		chip.setClickable(true);
		chip.setFocusable(true);
		return chip;
	}

	private void sendInput() {
		if ((input == null) || (assistant == null)) return;
		String t = input.getText().toString().trim();
		if (t.isEmpty()) return;
		input.setText("");
		assistant.processText(t, false);
	}

	private void scrollToBottom() {
		history.scrollToPosition(Math.max(0, adapter.getItemCount() - 1));
	}

	@Override
	public void onDestroyView() {
		if (assistant != null) assistant.removeListener(this);
		assistant = null;
		super.onDestroyView();
	}

	// ---- AssistantManager.Listener ------------------------------------------
	// The assistant broadcasts from background threads - hop to the UI thread first.

	@Override
	public void onStateChanged(@NonNull AssistantManager.State state) {
		View v = getView();
		if (v == null) return;
		v.post(() -> {
			if (waveform != null) {
				waveform.setActive((state == AssistantManager.State.LISTENING) ||
						(state == AssistantManager.State.SPEAKING));
			}
		});
	}

	@Override
	public void onMessage(@NonNull AssistantManager.Message m, int index) {
		View v = getView();
		if (v == null) return;
		v.post(() -> {
			if (adapter != null) {
				adapter.setMessages(assistant.getMessages());
				scrollToBottom();
			}
		});
	}

	@Override
	public void onProviderChanged(@NonNull String name) {
		// The provider name is not yet shown per-message; kept for future status line.
	}

	// ---- memory dialog -------------------------------------------------------

	private void showMemoryDialog() {
		if (assistant == null) return;
		var ctx = getContext();
		if (ctx == null) return;
		if (assistant.isCarMode()) {
			// Safety: no layered dialogs in the driving interface
			android.widget.Toast.makeText(ctx, R.string.assistant_settings_car_hint,
					android.widget.Toast.LENGTH_LONG).show();
			return;
		}
		AssistantSettings.showMemoryDialog(ctx, assistant);
	}

	// ---- adapter ---------------------------------------------------------------

	private static final class MessageAdapter extends RecyclerView.Adapter<MessageAdapter.Holder> {
		private final List<AssistantManager.Message> items = new ArrayList<>();

		void setMessages(List<AssistantManager.Message> l) {
			items.clear();
			items.addAll(l);
			notifyDataSetChanged();
		}

		@NonNull
		@Override
		public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			View v = LayoutInflater.from(parent.getContext())
					.inflate(R.layout.assistant_message_item, parent, false);
			return new Holder(v);
		}

		@Override
		public void onBindViewHolder(@NonNull Holder h, int position) {
			AssistantManager.Message m = items.get(position);
			h.text.setText(m.text);
			FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) h.bubble.getLayoutParams();
			lp.gravity = m.fromUser ? android.view.Gravity.END : android.view.Gravity.START;
			h.bubble.setLayoutParams(lp);
			h.bubble.setBackgroundResource(m.fromUser ? R.drawable.assistant_bubble_user_bg :
					m.error ? R.drawable.assistant_bubble_error_bg : R.drawable.assistant_bubble_bg);
			if (h.defaultTextColor == 0) h.defaultTextColor = h.text.getCurrentTextColor();
			h.text.setTextColor(m.error ? 0xFFFFFFFF : h.defaultTextColor);
		}

		@Override
		public int getItemCount() {
			return items.size();
		}

		static final class Holder extends RecyclerView.ViewHolder {
			final TextView text;
			final View bubble;
			int defaultTextColor;

			Holder(View v) {
				super(v);
				text = v.findViewById(R.id.assistant_message_text);
				bubble = v.findViewById(R.id.assistant_bubble);
			}
		}
	}
}
