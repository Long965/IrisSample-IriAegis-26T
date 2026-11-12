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
                StudentCsvParser.Result parsed = StudentCsvParser.parse(reader);
                FaceRepository repo = FaceRepository.getInstance(this);
                int count = 0, existing = 0, failed = parsed.skipped;
                for (StudentEntity student : parsed.students) {
                    try {
                        boolean isNew = repo.students().getById(student.studentId) == null;
                        repo.saveStudent(student, subjectId, false, false);
                        if (isNew) count++; else existing++;
                    } catch (RuntimeException saveError) { failed++; }
                }
                final int imported = count, alreadyPresent = existing, skipped = failed;
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    btnChooseCsv.setEnabled(true);
                    Toast.makeText(this, "Thêm mới: " + imported + ", đã tồn tại: " + alreadyPresent
                            + ", dòng lỗi: " + skipped, Toast.LENGTH_LONG).show();
                    if (imported + alreadyPresent > 0) { setResult(RESULT_OK); finish(); }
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
