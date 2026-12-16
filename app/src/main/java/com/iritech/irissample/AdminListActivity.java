package com.iritech.irissample;


import androidx.appcompat.app.AppCompatActivity;
import androidx.cardview.widget.CardView;



import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;

import android.graphics.drawable.GradientDrawable;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;





import java.util.ArrayList;





public class AdminListActivity extends AppCompatActivity {


    private ListView listViewAdmins;
    private TextView textViewEmpty;
    private Button buttonAddAdmin;
    private ImageButton buttonImportAdminCsv;
    private DatabaseHelper dbHelper;
    private AdminAdapter adapter;
    private ArrayList<Admin> adminList;
    private final ArrayList<Admin> allAdmins = new ArrayList<>();
    private EditText editSearchAdmin;
    private TextView textAdminCount;
    private Bundle screenIdentity;
    private String currentUserEmail;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_admin_list);
        FeatureUi.backArrow(this);

        dbHelper = DatabaseHelper.getInstance(this);

        // Lay email cua Super Admin dang dang nhap
        currentUserEmail = getIntent().getStringExtra("USER_EMAIL");
        if (!AccessPolicy.matchesIntentEmail(getIntent())
                || !AccessPolicy.require(this, dbHelper, AccessPolicy.Action.ADMIN_MANAGE, null)) {
            finish();
            return;
        }
        currentUserEmail = AccessPolicy.email();
        screenIdentity = savedInstanceState == null
                ? ExistingStudentEnrollmentRepository.identity(this)
                : savedInstanceState.getBundle("admin_list_identity");
        if (!hasScreenAccess()) { finish(); return; }
        if (!ImportPermissions.canImportTeachers(dbHelper, currentUserEmail)) {
            Toast.makeText(this, "Chỉ Super Admin được quản lý giáo viên", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        listViewAdmins = findViewById(R.id.listViewAdmins);
        textViewEmpty = findViewById(R.id.textViewEmpty);
        buttonAddAdmin = findViewById(R.id.buttonAddAdmin);
        buttonImportAdminCsv = findViewById(R.id.buttonImportAdminCsv);
        editSearchAdmin = findViewById(R.id.editSearchAdmin);
        textAdminCount = findViewById(R.id.textAdminCount);

        adminList = new ArrayList<>();
        adapter = new AdminAdapter();
        listViewAdmins.setAdapter(adapter);
        if (savedInstanceState != null) {
            editSearchAdmin.setText(savedInstanceState.getString("admin_search", ""));
        }
        editSearchAdmin.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                filterAdmins();
            }
            @Override public void afterTextChanged(Editable value) { }
        });

        // Click vào item để xem chi tiết Admin
        listViewAdmins.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (!hasScreenAccess()) { denyScreen(); return; }
                Admin admin = adminList.get(position);
                // Mở AdminDetailActivity để xem/sửa thông tin Admin
                Intent intent = new Intent(AdminListActivity.this, AdminDetailActivity.class);
                intent.putExtra("SUPER_ADMIN_EMAIL", currentUserEmail); // Email Super Admin hiện tại
                intent.putExtra("TARGET_ADMIN_EMAIL", admin.email); // Email Admin được chọn
                intent.putExtra(AdminDetailActivity.IDENTITY, new Bundle(screenIdentity));
                startActivity(intent);
            }
        });

        buttonAddAdmin.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!hasScreenAccess()) { denyScreen(); return; }
                // Chuyen sang RegisterAdminActivity de them Admin moi
                Intent intent = new Intent(AdminListActivity.this, RegisterAdminActivity.class);
                intent.putExtra(RegisterAdminActivity.IDENTITY, new Bundle(screenIdentity));
                intent.putExtra("SUPER_ADMIN_EMAIL", currentUserEmail); // Truyền email Super Admin để xác thực
                intent.putExtra("MODE", "CREATE_ADMIN"); // Chế độ tạo Admin mới (không phải tạo Super Admin đầu tiên)
                startActivity(intent);
            }
        });
        if (getResources().getBoolean(R.bool.show_session_tools)) {

            View auditButton = findViewById(R.id.buttonAuditLog);
            auditButton.setVisibility(new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode() ? View.VISIBLE : View.GONE);
            auditButton.setOnClickListener(v -> {
                if (!hasScreenAccess()) { denyScreen(); return; }
                startActivity(AuditLogActivity.intent(this));
            });
            View statusButton = findViewById(R.id.buttonAdminStatus);
            statusButton.setVisibility(new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode() ? View.VISIBLE : View.GONE);
            statusButton.setOnClickListener(v -> {
                if (!hasScreenAccess()) { denyScreen(); return; }
                startActivity(AdminStatusActivity.intent(this));
            });
        }

        buttonImportAdminCsv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openAdminCsvPicker();
            }
        });

        loadAdminList();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        // Load lai danh sach khi quay ve
        loadAdminList();
    }

    private void loadAdminList() {
        if (!hasScreenAccess()) { denyScreen(); return; }
        allAdmins.clear();
        adminList.clear();

        try (Cursor cursor = dbHelper.getAllAdmins()) {
        if (cursor != null && cursor.moveToFirst()) {
            do {
                Admin admin = new Admin();
                admin.id = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_ID));
                admin.email = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_EMAIL));
                admin.fullName = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_FULL_NAME));
                admin.phone = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_PHONE));

                int codeIndex = cursor.getColumnIndex(DatabaseHelper.COL_ADMIN_CODE);
                if (codeIndex != -1) {
                    admin.adminCode = cursor.getString(codeIndex);
                }

                int photoIndex = cursor.getColumnIndex(DatabaseHelper.COL_ADMIN_PHOTO);
                if (photoIndex != -1) {
                    admin.photoPath = cursor.getString(photoIndex);
                }

                allAdmins.add(admin);
            } while (cursor.moveToNext());
        }
        }
        filterAdmins();
    }

    private void filterAdmins() {
        if (!hasScreenAccess()) { denyScreen(); return; }
        adminList.clear();
        String query = editSearchAdmin.getText().toString();
        for (Admin admin : allAdmins) {
            if (VietnameseStringUtils.containsIgnoreCaseAndAccents(admin.fullName, query)
                    || VietnameseStringUtils.containsIgnoreCaseAndAccents(admin.email, query)
                    || VietnameseStringUtils.containsIgnoreCaseAndAccents(admin.adminCode, query)) {
                adminList.add(admin);
            }
        }
        textAdminCount.setText(getString(R.string.admin_search_count, adminList.size(), allAdmins.size()));
        textViewEmpty.setText(allAdmins.isEmpty() ? R.string.admin_list_empty : R.string.admin_search_empty);

        if (adminList.isEmpty()) {
            listViewAdmins.setVisibility(View.GONE);
            textViewEmpty.setVisibility(View.VISIBLE);
        } else {
            listViewAdmins.setVisibility(View.VISIBLE);
            textViewEmpty.setVisibility(View.GONE);
        }

        adapter.notifyDataSetChanged();
    }

    private boolean hasScreenAccess() {
        return screenIdentity != null && AccessPolicy.matchesIntentEmail(getIntent())
                && new ExistingStudentEnrollmentRepository(this, null, screenIdentity).sameIdentity()
                && AccessPolicy.can(dbHelper, AccessPolicy.Action.ADMIN_MANAGE, null);
    }

    private void denyScreen() {
        allAdmins.clear();
        if (adminList != null) adminList.clear();
        if (adapter != null) adapter.notifyDataSetChanged();
        finish();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBundle("admin_list_identity", screenIdentity);
        if (editSearchAdmin != null) state.putString("admin_search", editSearchAdmin.getText().toString());
    }

    // ============ IMPORT ADMIN CSV ============
    private void openAdminCsvPicker() {
        if (!hasScreenAccess()) { denyScreen(); return; }
        startActivity(new Intent(this, TeacherCsvImportActivity.class)
                .putExtra("USER_EMAIL", currentUserEmail)
                .putExtra(TeacherCsvImportActivity.IDENTITY, new Bundle(screenIdentity)));
    }

    static boolean isTeacherCsvHeader(String header) {
        return TeacherCsvParser.isHeader(header);
    }
    // Adapter cho ListView
    private class AdminAdapter extends BaseAdapter {

        @Override
        public int getCount() {
            return adminList.size();
        }

        @Override
        public Object getItem(int position) {
            return adminList.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            if (convertView == null) {
                convertView = LayoutInflater.from(AdminListActivity.this)
                        .inflate(R.layout.item_admin, parent, false);
            }

            final Admin admin = adminList.get(position);

            TextView textViewFullName = convertView.findViewById(R.id.textViewFullName);
            TextView textViewEmail = convertView.findViewById(R.id.textViewEmail);
            TextView textViewPhone = convertView.findViewById(R.id.textViewPhone);
            TextView textViewInitials = convertView.findViewById(R.id.textViewInitials);
            TextView textViewAdminCode = convertView.findViewById(R.id.textViewAdminCode);
            CardView cardViewPhoto = convertView.findViewById(R.id.cardViewPhoto);
            ImageView imageViewPhoto = convertView.findViewById(R.id.imageViewPhoto);

            textViewFullName.setText(admin.fullName);
            textViewEmail.setText(admin.email);
            textViewPhone.setText(admin.phone != null && !admin.phone.isEmpty() ?
                    admin.phone : "Chưa có số điện thoại");

            // Hien thi ma so giang vien
            if (!TextUtils.isEmpty(admin.adminCode)) {
                textViewAdminCode.setText(admin.adminCode);
                textViewAdminCode.setVisibility(View.VISIBLE);
            } else {
                textViewAdminCode.setVisibility(View.GONE);
            }

            // Hien thi avatar: anh hoac chu cai viet tat (co cache chong lag)
            boolean hasPhoto = false;
            Bitmap bitmap = !TextUtils.isEmpty(admin.photoPath)
                    ? ImageCache.loadThumbnail(admin.photoPath, 4) : null;
            if (bitmap != null) {
                imageViewPhoto.setImageBitmap(bitmap);
                cardViewPhoto.setVisibility(View.VISIBLE);
                textViewInitials.setVisibility(View.GONE);
                hasPhoto = true;
            }

            if (!hasPhoto) {
                cardViewPhoto.setVisibility(View.GONE);
                textViewInitials.setVisibility(View.VISIBLE);
                textViewInitials.setText(getInitials(admin.fullName));

                // Set color based on position
                int[] colors = {0xFF3BA8A8, 0xFF7E57C2, 0xFFFF8A65, 0xFF43A047, 0xFF039BE5, 0xFFE53935};
                int color = colors[position % colors.length];
                GradientDrawable bg = (GradientDrawable) textViewInitials.getBackground().mutate();
                bg.setColor(color);
            }

            // Xử lý click vào toàn bộ item để xem chi tiết
            convertView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!hasScreenAccess()) { denyScreen(); return; }
                    // Mở AdminDetailActivity để xem/sửa thông tin Admin
                    Intent intent = new Intent(AdminListActivity.this, AdminDetailActivity.class);
                    intent.putExtra("SUPER_ADMIN_EMAIL", currentUserEmail);
                    intent.putExtra("TARGET_ADMIN_EMAIL", admin.email);
                    intent.putExtra(AdminDetailActivity.IDENTITY, new Bundle(screenIdentity));
                    startActivity(intent);
                }
            });

            return convertView;
        }
    }

    // Class model cho Admin
    private static class Admin {
        String id;
        String email;
        String fullName;
        String phone;
        String adminCode;
        String photoPath;
    }

    /**
     * Lay chu cai viet tat tu ho ten (vi du: "Nguyen Van A" -> "NA")
     */
    private String getInitials(String fullName) {
        if (TextUtils.isEmpty(fullName) || fullName.trim().isEmpty()) return "?";
        String[] parts = fullName.trim().split("\\s+");
        if (parts.length == 1) {
            return parts[0].substring(0, 1).toUpperCase();
        }
        String first = parts[0].substring(0, 1).toUpperCase();
        String last = parts[parts.length - 1].substring(0, 1).toUpperCase();
        return first + last;
    }
}
