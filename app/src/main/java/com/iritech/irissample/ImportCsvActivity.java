package com.iritech.irissample;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.Toast;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import com.iritech.irissample.database.StudentEntity;
import com.iritech.irissample.database.face.FaceRepository;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ImportCsvActivity extends AppCompatActivity {
    private static final int REQUEST_CODE_PICK_CSV = 1;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private String subjectId;
    private Button btnChooseCsv;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_import_csv);
        subjectId = getIntent().getStringExtra("subject_id");
        btnChooseCsv = findViewById(R.id.btnChooseCsv);
        btnChooseCsv.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/csv", "application/csv", "text/plain"});
            startActivityForResult(intent, REQUEST_CODE_PICK_CSV);
        });
    }

    @Override protected void onActivityResult(int request, int result, @Nullable Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQUEST_CODE_PICK_CSV || result != Activity.RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        btnChooseCsv.setEnabled(false);
        worker.execute(() -> importCsv(uri));
    }

    private void importCsv(Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IllegalArgumentException("Không thể mở file CSV");
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                reader.mark(1);
                if (reader.read() != 0xFEFF) reader.reset();
                reader.readLine();
                FaceRepository repo = FaceRepository.getInstance(this);
                int count = 0;
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.trim().isEmpty()) continue;
                    String[] tokens = line.split(",", -1);
                    if (tokens.length < 4) continue;
                    String id = tokens[0].trim(), name = tokens[1].trim();
                    if (id.isEmpty() || name.isEmpty()) continue;
                    String password = tokens.length > 4 ? tokens[4].trim() : "";
                    String path = tokens.length > 5 ? tokens[5].trim() : "";
                    StudentEntity student = new StudentEntity(id, name, tokens[3].trim(), tokens[2].trim(),
                            path.isEmpty() || "NULL".equalsIgnoreCase(path) ? null : path, password, null);
                    repo.saveStudent(student, subjectId, false, false);
                    count++;
                }
                final int imported = count;
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    btnChooseCsv.setEnabled(true);
                    Toast.makeText(this, "Đã xử lý " + imported + " sinh viên", Toast.LENGTH_LONG).show();
                    if (imported > 0) { setResult(RESULT_OK); finish(); }
                });
            }
        } catch (Exception e) {
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                btnChooseCsv.setEnabled(true);
                Toast.makeText(this, "Lỗi import CSV: " + e.getMessage(), Toast.LENGTH_LONG).show();
            });
        }
    }

    @Override protected void onDestroy() { worker.shutdown(); super.onDestroy(); }
}
