package com.mes.canteen;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

public class MainActivity extends Activity {

    private DBHelper db;
    private EditText etName, etEmail, etPassword;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        db = new DBHelper(this);
        etName = findViewById(R.id.etName);
        etEmail = findViewById(R.id.etEmail);
        etPassword = findViewById(R.id.etPassword);

        Button btnLogin = findViewById(R.id.btnLogin);
        Button btnRegister = findViewById(R.id.btnRegister);

        btnLogin.setOnClickListener(v -> {
            String email = etEmail.getText().toString().trim();
            String password = etPassword.getText().toString().trim();
            if (email.isEmpty() || password.isEmpty()) {
                toast("Enter email and password");
                return;
            }
            DBHelper.User user = db.login(email, password);
            if (user == null) {
                toast("Invalid email or password");
                return;
            }
            openHome(user);
        });

        btnRegister.setOnClickListener(v -> {
            String name = etName.getText().toString().trim();
            String email = etEmail.getText().toString().trim();
            String password = etPassword.getText().toString().trim();
            if (name.isEmpty() || email.isEmpty() || password.isEmpty()) {
                toast("Fill name, email and password to register");
                return;
            }
            if (password.length() < 4) {
                toast("Password should be at least 4 characters");
                return;
            }
            boolean ok = db.registerStudent(name, email, password);
            if (!ok) {
                toast("This email is already registered. Please login.");
                return;
            }
            toast("Registered. Now login.");
            DBHelper.User user = db.login(email, password);
            if (user != null) openHome(user);
        });
    }

    private void openHome(DBHelper.User user) {
        Intent intent;
        if ("admin".equals(user.role)) {
            intent = new Intent(this, AdminActivity.class);
        } else {
            intent = new Intent(this, StudentActivity.class);
        }
        intent.putExtra("user_id", user.id);
        intent.putExtra("user_name", user.name);
        startActivity(intent);
        finish();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }
}
