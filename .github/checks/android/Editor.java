package test.dictate.editor;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.Button;
import android.widget.LinearLayout;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public class Editor extends Activity {
    private EditText plain, numeric, password, virtualEditor;
    private Button outside;

    private void showKeyboard(EditText field) {
        field.requestFocus();
        field.post(() -> getSystemService(android.view.inputmethod.InputMethodManager.class)
                .showSoftInput(field, 0));
    }

    // Change focus without moving the selection with a tap.
    public boolean onKeyDown(int key, KeyEvent event) {
        if (plain != null) {
            switch (key) {
                case KeyEvent.KEYCODE_F1: outside.requestFocus(); return true;
                case KeyEvent.KEYCODE_F2:
                    showKeyboard(plain);
                    plain.setSelection(7, 18);
                    return true;
                case KeyEvent.KEYCODE_F3: showKeyboard(numeric); return true;
                case KeyEvent.KEYCODE_F4: showKeyboard(password); return true;
                case KeyEvent.KEYCODE_F5: showKeyboard(virtualEditor); return true;
                case KeyEvent.KEYCODE_F6:
                    plain.setShowSoftInputOnFocus(false);
                    plain.requestFocus();
                    getSystemService(android.view.inputmethod.InputMethodManager.class)
                        .hideSoftInputFromWindow(plain.getWindowToken(), 0);
                    return true;
            }
        }
        return super.onKeyDown(key, event);
    }

    public void onCreate(Bundle state) {
        super.onCreate(state);
        EditText field = new EditText(this);

        if (Intent.ACTION_SEND.equals(getIntent().getAction())) {
            setContentView(field);
            Uri uri = getIntent().getParcelableExtra(Intent.EXTRA_STREAM, Uri.class);
            try (InputStream source = getContentResolver().openInputStream(uri)) {
                String report = new String(source.readAllBytes(), StandardCharsets.UTF_8);
                // Only numeric timings from the test recordings may enter the CI log.
                java.util.regex.Matcher timings = java.util.regex.Pattern.compile(
                    "Recognition succeeded (Studio|Overlay) in ([0-9]+) ms after stop"
                ).matcher(report);
                while (timings.find()) {
                    android.util.Log.i("DictateTiming", timings.group(1) + " stop-to-result " + timings.group(2) + " ms");
                }
                field.setText(report.contains("[FATAL]") && report.contains(" at ") &&
                              report.contains("Android " + android.os.Build.VERSION.RELEASE) && !report.contains("one zero zero")
                              ? "Crash report verified" : "Missing crash details");
            } catch (Exception e) {
                field.setText(e.toString());
            }
        } else {
            LinearLayout panel = new LinearLayout(this);
            panel.setOrientation(LinearLayout.VERTICAL);
            plain = field;
            // Many rich editors accept input from keyboards but reject wholesale replacement.
            plain.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public boolean performAccessibilityAction(View view, int action, Bundle args) {
                    if (action == AccessibilityNodeInfo.ACTION_SET_TEXT) return false;
                    return super.performAccessibilityAction(view, action, args);
                }
            });
            numeric = new EditText(this);
            numeric.setInputType(InputType.TYPE_CLASS_NUMBER);
            numeric.setHint("Number");
            password = new EditText(this);
            password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            password.setHint("Password");
            // Exercise the IME path when the host exposes no editable node.
            virtualEditor = new EditText(this) {
                @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(info);
                    info.setClassName(View.class.getName());
                    info.setEditable(false);
                    info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT);
                }
            };
            virtualEditor.setHint("IME only");
            outside = new Button(this);
            outside.setFocusableInTouchMode(true);
            outside.setText("Outside the editor");
            panel.addView(plain);
            panel.addView(numeric);
            panel.addView(password);
            panel.addView(outside);
            panel.addView(virtualEditor);
            setContentView(panel);
            field.setText("Before [selection] after");
            field.requestFocus();
            field.setSelection(7, 18);
        }
    }
}
