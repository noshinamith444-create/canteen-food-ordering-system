package com.mes.canteen;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.Locale;

/**
 * Login / register. Students use Firebase Authentication
 * (Email/Password) and their profile lives in Firestore users/{uid}.
 * The demo manager login (admin@canteen / admin123) is checked
 * locally, but all menu/order data is still read/written in
 * Firestore, so manager and students stay in sync across phones.
 */
public class MainActivity extends Activity {

    private EditText etName, etEmail, etPassword;
    private Button btnLogin, btnRegister;
    private boolean busy = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Firebase.init(this);
        if ("admin".equals(Firebase.savedRole)) {
            openAdmin();
            return;
        }
        if ("student".equals(Firebase.savedRole) && Firebase.uid != null && Firebase.refreshToken != null) {
            openStudent(Firebase.savedName == null ? "Student" : Firebase.savedName,
                    Firebase.savedEmail == null ? "" : Firebase.savedEmail);
            return;
        }
        setContentView(R.layout.activity_main);

        etName = findViewById(R.id.etName);
        etEmail = findViewById(R.id.etEmail);
        etPassword = findViewById(R.id.etPassword);
        btnLogin = findViewById(R.id.btnLogin);
        btnRegister = findViewById(R.id.btnRegister);
        TextView btnForgot = findViewById(R.id.btnForgot);

        btnLogin.setOnClickListener(v -> {
            String email = etEmail.getText().toString().trim().toLowerCase(Locale.US);
            String password = etPassword.getText().toString();
            if (email.isEmpty() || password.isEmpty()) {
                toast("Enter email and password");
                return;
            }
            if ("admin@canteen".equals(email) && "admin123".equals(password)) {
                Firebase.clearSession();
                Firebase.saveSession(this, "admin", "Canteen Manager", email);
                openAdmin();
                return;
            }
            login(email, password, etName.getText().toString().trim());
        });

        btnRegister.setOnClickListener(v -> {
            String name = etName.getText().toString().trim();
            String email = etEmail.getText().toString().trim().toLowerCase(Locale.US);
            String password = etPassword.getText().toString();
            if (name.isEmpty() || email.isEmpty() || password.isEmpty()) {
                toast("Fill name, email and password to register");
                return;
            }
            if (password.length() < 6) {
                toast("Password should be at least 6 characters");
                return;
            }
            register(name, email, password);
        });

        btnForgot.setOnClickListener(v -> {
            String email = etEmail.getText().toString().trim().toLowerCase(Locale.US);
            if (email.isEmpty()) {
                toast("Type your email above, then tap Forgot password");
                return;
            }
            setBusy(true, "Sending reset email…");
            new Thread(() -> {
                String error = null;
                try { Firebase.sendPasswordReset(email); }
                catch (Exception e) { error = DBHelper.message(e); }
                final String err = error;
                runOnUiThread(() -> {
                    setBusy(false, null);
                    toast(err == null
                            ? "Password reset email sent to " + email + " 📧"
                            : err);
                });
            }).start();
        });
    }

    private void register(String name, String email, String password) {
        setBusy(true, "Creating account…");
        new Thread(() -> {
            String error = null;
            try {
                String uid = Firebase.signUp(email, password);
                JSONObject f = new JSONObject();
                f.put("name", Firebase.str(name));
                f.put("email", Firebase.str(email));
                f.put("role", Firebase.str("student"));
                f.put("strikes", Firebase.integer(0));
                f.put("blockedUntil", Firebase.integer(0));
                f.put("favourites", Firebase.strArray(new java.util.ArrayList<>()));
                Firebase.set("users", uid, f);
            } catch (Exception e) { error = DBHelper.message(e); }
            final String err = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                setBusy(false, null);
                if (err != null) { toast(err); return; }
                new AlertDialog.Builder(this)
                        .setTitle("Registered 🎉")
                        .setMessage("Welcome, " + name + "!\n\nYour account is ready. "
                                + "You can browse the menu and place orders right away.")
                        .setPositiveButton("OK", (d, w) -> openStudent(name, email))
                        .setOnCancelListener(d -> openStudent(name, email))
                        .show();
            });
        }).start();
    }

    private void login(String email, String password, String typedName) {
        setBusy(true, "Logging in…");
        new Thread(() -> {
            String error = null;
            String name = typedName;
            try {
                String uid = Firebase.signIn(email, password);
                Firebase.Doc doc = Firebase.get("users", uid);
                if (doc != null) {
                    name = Firebase.getStr(doc.fields, "name", name);
                } else {
                    // Account exists in Auth but profile doc is missing
                    // (e.g. created in console): create it now.
                    if (name == null || name.isEmpty())
                        name = email.contains("@") ? email.substring(0, email.indexOf('@')) : email;
                    JSONObject f = new JSONObject();
                    f.put("name", Firebase.str(name));
                    f.put("email", Firebase.str(email));
                    f.put("role", Firebase.str("student"));
                    f.put("strikes", Firebase.integer(0));
                    f.put("blockedUntil", Firebase.integer(0));
                    f.put("favourites", Firebase.strArray(new java.util.ArrayList<>()));
                    Firebase.set("users", uid, f);
                }
            } catch (Exception e) { error = DBHelper.message(e); }
            final String err = error, finalName = name;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                setBusy(false, null);
                if (err != null) { toast(err); return; }
                openStudent(finalName, email);
            });
        }).start();
    }

    private void setBusy(boolean busy, String label) {
        this.busy = busy;
        btnLogin.setEnabled(!busy);
        btnRegister.setEnabled(!busy);
        btnLogin.setText(busy && label != null ? label : "Login");
    }

    private void openStudent(String name, String email) {
        Firebase.saveSession(this, "student", name, email);
        Intent intent = new Intent(this, StudentActivity.class);
        intent.putExtra("user_id", Firebase.uid);
        intent.putExtra("user_name", name);
        intent.putExtra("user_email", email);
        startActivity(intent);
        finish();
    }

    private void openAdmin() {
        startActivity(new Intent(this, AdminActivity.class));
        finish();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }
}
