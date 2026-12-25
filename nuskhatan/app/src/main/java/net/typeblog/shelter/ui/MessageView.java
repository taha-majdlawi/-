package net.typeblog.shelter.ui;

import android.app.Activity;
import android.view.View;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import net.typeblog.shelter.R;

// Drives view_message.xml: a title, a text, and either a spinner or one big button
class MessageView {
    private final Activity mActivity;

    MessageView(Activity activity) {
        mActivity = activity;
    }

    void showProgress(int title, int text) {
        show(title, text);
        mActivity.findViewById(R.id.message_progress).setVisibility(View.VISIBLE);
        mActivity.findViewById(R.id.message_button).setVisibility(View.GONE);
    }

    void showAction(int title, int text, int button, Runnable action) {
        show(title, text);
        mActivity.findViewById(R.id.message_progress).setVisibility(View.GONE);
        TextView view = mActivity.findViewById(R.id.message_button);
        view.setVisibility(View.VISIBLE);
        view.setText(button);
        view.setOnClickListener((v) -> action.run());
    }

    void showNote(int note) {
        TextView view = mActivity.findViewById(R.id.message_note);
        view.setText(note);
        view.setVisibility(View.VISIBLE);
    }

    private void show(int title, int text) {
        ((TextView) mActivity.findViewById(R.id.message_title)).setText(title);
        TextView body = mActivity.findViewById(R.id.message_text);
        body.setVisibility(text == 0 ? View.GONE : View.VISIBLE);
        if (text != 0) body.setText(text);
        mActivity.findViewById(R.id.message_note).setVisibility(View.GONE);
    }

    // Keep the content clear of the system bars and the keyboard
    static void applyInsets(Activity activity) {
        ViewCompat.setOnApplyWindowInsetsListener(activity.findViewById(R.id.root), (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            v.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
    }
}
