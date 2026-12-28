package test.dictate.editor;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.EditText;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public class Editor extends Activity {
    public void onCreate(Bundle state) {
        super.onCreate(state);
        EditText field = new EditText(this);
        setContentView(field);
        if (getIntent().getBooleanExtra("probe", false)) {
            new Thread(() -> probe(field)).start();
            return;
        }
        if (Intent.ACTION_SEND.equals(getIntent().getAction())) {
            Uri uri = getIntent().getParcelableExtra(Intent.EXTRA_STREAM, Uri.class);
            try (InputStream source = getContentResolver().openInputStream(uri)) {
                String report = new String(source.readAllBytes(), StandardCharsets.UTF_8);
                field.setText(report.contains("[FATAL]") && report.contains(" at ") &&
                              report.contains("Android " + android.os.Build.VERSION.RELEASE) && !report.contains("one zero zero")
                              ? "Crash report verified" : "Missing crash details");
            } catch (Exception e) {
                field.setText(e.toString());
            }
        } else {
            field.setText("Before [selection] after");
            field.requestFocus();
            field.setSelection(7, 18);
        }
    }

    private void probe(EditText field) {
        android.media.AudioRecord recorder = new android.media.AudioRecord(
            android.media.MediaRecorder.AudioSource.MIC, 16000, 16, 2, 16384);
        try {
            recorder.startRecording();
            byte[] data = new byte[16000 * 2 * 13];
            int count = recorder.read(data, 0, data.length);
            try (java.io.FileOutputStream out = openFileOutput("probe.raw", MODE_PRIVATE)) {
                out.write(data, 0, count);
            }
            runOnUiThread(() -> field.setText("Probe done"));
        } catch (Exception e) {
            runOnUiThread(() -> field.setText(e.toString()));
        } finally {
            recorder.release();
        }
    }
}
