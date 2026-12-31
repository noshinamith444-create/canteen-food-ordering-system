package com.mes.canteen;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Canteen manager: add menu items with photos (from gallery),
 * manage stock, handle orders (Ready / Collected & Paid / No-show)
 * and see the daily report. Plain Java/XML, no framework.
 */
public class AdminActivity extends Activity {

    private static final int PICK_IMAGE = 101;

    private DBHelper db;
    private String tab = "Menu";
    private LinearLayout content, tabsBox;

    // Add-item form state
    private EditText etName, etPrice, etStock;
    private Spinner spSession, spVeg;
    private String orderSearch = "";
    private LinearLayout ordersListBox;
    private ImageView imgPreview;
    private TextView imgLabel;
    private String pendingPhotoBase64 = null;  // photo chosen for the new item
    private String imageForItemId = null;      // existing item getting a new photo
    private final Handler poller = new Handler(Looper.getMainLooper());
    private boolean polling = false;
    private boolean dialogOpen = false;
    private boolean addFormExpanded = false;   // add-item form collapsed by default

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        db = new DBHelper();
        buildUi();
        refresh();
        loadFromCloud(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        loadFromCloud(false);
        startPolling();
    }

    @Override
    protected void onPause() {
        super.onPause();
        polling = false;
        poller.removeCallbacksAndMessages(null);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        polling = false;
        poller.removeCallbacksAndMessages(null);
    }

    /** Refresh menu/stock/orders from Firestore (multi-phone sync).
     *  While the manager is typing (add-item form open, search focused
     *  or a dialog open) only safe parts re-render, so input/focus
     *  is never lost. */
    private void loadFromCloud(boolean first) {
        db.loadAll(error -> {
            if (isFinishing() || isDestroyed()) return;
            if (error != null) {
                if (first || !db.loadedOnce)
                    toast("Could not load from server: " + error);
                return;
            }
            if (dialogOpen) return;
            renderTabs();
            if ("Orders".equals(tab)) {
                // Rebuild prep summary + groups, but keep the search
                // box (and its focus/text) untouched when focused.
                View focused = getCurrentFocus();
                if (focused instanceof EditText) renderOrderGroups();
                else renderOrdersTab();
            } else if ("Menu".equals(tab)) {
                if (!addFormExpanded) renderMenuTab();
            } else {
                renderReportTab();
            }
        });
    }

    private void startPolling() {
        if (polling) return;
        polling = true;
        poller.postDelayed(new Runnable() {
            @Override public void run() {
                if (!polling) return;
                loadFromCloud(false);
                poller.postDelayed(this, 5000);
            }
        }, 5000);
    }

    /** Run a cloud write, toast on error, then refresh from server. */
    private void afterWrite(String okMsg, String error) {
        if (error != null) toast(error);
        else if (okMsg != null) toast(okMsg);
        loadFromCloud(false);
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.LIGHT);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, 0, 0, Ui.dp(this, 30));
        scroll.addView(root);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable hBg = Ui.headerGradient();
        float r = Ui.dp(this, 26);
        hBg.setCornerRadii(new float[]{0, 0, 0, 0, r, r, r, r});
        header.setBackground(hBg);
        header.setElevation(Ui.dp(this, 4));
        header.setPadding(Ui.dp(this, 20), Ui.dp(this, 26), Ui.dp(this, 20), Ui.dp(this, 20));
        LinearLayout top = Ui.row(this);
        TextView title = Ui.text(this, "Canteen Manager 🧑‍🍳", 21, Ui.WHITE, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        top.addView(title);
        TextView logout = Ui.text(this, "Logout", 12, Ui.WHITE, true);
        logout.setBackground(Ui.rounded(Color.parseColor("#33FFFFFF"), 20, this));
        logout.setPadding(Ui.dp(this, 13), Ui.dp(this, 7), Ui.dp(this, 13), Ui.dp(this, 7));
        logout.setOnClickListener(v -> {
            Firebase.clearSession();
            startActivity(new Intent(this, MainActivity.class));
            finish();
        });
        top.addView(logout);
        header.addView(top);
        header.addView(Ui.text(this, "Menu, stock, orders & daily sales", 12,
                Color.parseColor("#FFF0E8"), false));
        root.addView(header);

        tabsBox = Ui.row(this);
        tabsBox.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 4));
        root.addView(tabsBox);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content);

        setContentView(scroll);
    }

    private void refresh() {
        renderTabs();
        if ("Menu".equals(tab)) renderMenuTab();
        else if ("Orders".equals(tab)) renderOrdersTab();
        else renderReportTab();
    }

    private void renderTabs() {
        tabsBox.removeAllViews();
        int pending = 0;
        for (DBHelper.Order o : db.getAllOrders())
            if (DBHelper.STATUS_PENDING.equals(o.status)) pending++;
        String[] tabs = {"🍽️ Menu", "🧾 Orders" + (pending > 0 ? " (" + pending + ")" : ""), "📊 Report"};
        String[] keys = {"Menu", "Orders", "Report"};
        for (int i = 0; i < tabs.length; i++) {
            final String key = keys[i];
            boolean selected = key.equals(tab);
            TextView chip = Ui.text(this, tabs[i], 13, selected ? Ui.WHITE : Ui.DARK, true);
            chip.setSingleLine(true);
            chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            chip.setGravity(Gravity.CENTER);
            chip.setBackground(selected ? Ui.rounded(Ui.PRIMARY, 24, this)
                    : Ui.roundedStroke(Ui.WHITE, Color.parseColor("#E0E0E6"), 24, this));
            chip.setPadding(Ui.dp(this, 6), Ui.dp(this, 9), Ui.dp(this, 6), Ui.dp(this, 9));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            lp.setMargins(0, 0, i < tabs.length - 1 ? Ui.dp(this, 8) : 0, 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> { tab = key; refresh(); });
            tabsBox.addView(chip);
        }
    }

    // ---------------- Menu tab ----------------

    private void renderMenuTab() {
        content.removeAllViews();
        content.addView(orderingControlCard());

        // Add item card (collapsed; tap header to expand the form)
        LinearLayout form = Ui.card(this);
        LinearLayout header = Ui.row(this);
        TextView title = Ui.text(this, "➕  Add new item", 17, Ui.DARK, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        header.addView(title);
        TextView chevron = Ui.text(this, addFormExpanded ? "▴" : "▾", 20, Ui.GREY, true);
        header.addView(chevron);
        form.addView(header);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(addFormExpanded ? View.VISIBLE : View.GONE);
        header.setOnClickListener(v -> {
            addFormExpanded = !addFormExpanded;
            body.setVisibility(addFormExpanded ? View.VISIBLE : View.GONE);
            chevron.setText(addFormExpanded ? "▴" : "▾");
        });
        body.addView(Ui.spacer(this, 10));

        // Photo picker row
        LinearLayout photoRow = Ui.row(this);
        imgPreview = new ImageView(this);
        imgPreview.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 84), Ui.dp(this, 84)));
        imgPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        imgPreview.setBackground(Ui.rounded(Color.parseColor("#FFF1E0"), 14, this));
        imgPreview.setClipToOutline(true);
        if (pendingPhotoBase64 != null) {
            Bitmap b = Ui.decodeBase64(pendingPhotoBase64);
            if (b != null) imgPreview.setImageBitmap(b);
        }
        photoRow.addView(imgPreview);

        LinearLayout photoInfo = new LinearLayout(this);
        photoInfo.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams pilp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        pilp.setMargins(Ui.dp(this, 14), 0, 0, 0);
        photoInfo.setLayoutParams(pilp);
        imgLabel = Ui.text(this, pendingPhotoBase64 == null
                ? "No photo yet\nStudents see a colourful placeholder"
                : "Photo selected ✓", 13, Ui.GREY, false);
        photoInfo.addView(imgLabel);
        photoInfo.addView(Ui.spacer(this, 8));
        Button pick = new Button(this);
        pick.setText("📷  Choose photo");
        pick.setAllCaps(false);
        pick.setTextColor(Ui.WHITE);
        pick.setBackground(Ui.rounded(Ui.ORANGE, 12, this));
        pick.setOnClickListener(v -> pickImage(null));
        photoInfo.addView(pick);
        photoRow.addView(photoInfo);
        body.addView(photoRow);
        body.addView(Ui.spacer(this, 12));

        etName = input("Item name, e.g. Chicken Biriyani");
        etPrice = input("Price in ₹, e.g. 90");
        etPrice.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        etStock = input("Stock / portions, e.g. 80");
        etStock.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        body.addView(etName);
        body.addView(Ui.spacer(this, 10));
        body.addView(etPrice);
        body.addView(Ui.spacer(this, 10));
        body.addView(etStock);
        body.addView(Ui.spacer(this, 10));

        spSession = new Spinner(this);
        spSession.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, DBHelper.SESSIONS));
        spSession.setBackground(Ui.roundedStroke(Ui.LIGHT, Color.parseColor("#E0E0E6"), 12, this));
        spSession.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        body.addView(spSession);
        body.addView(Ui.spacer(this, 10));
        spVeg = vegSpinner(true);
        body.addView(spVeg);
        body.addView(Ui.spacer(this, 14));

        Button add = new Button(this);
        add.setText("Add item to menu");
        add.setAllCaps(false);
        add.setTextSize(16);
        add.setTextColor(Ui.WHITE);
        add.setBackground(Ui.rounded(Ui.PRIMARY, 12, this));
        add.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
        add.setOnClickListener(v -> addItem());
        body.addView(add);
        form.addView(body);
        content.addView(form);

        TextView heading = Ui.text(this, "Today's menu", 18, Ui.DARK, true);
        heading.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 2));
        content.addView(heading);

        for (DBHelper.MenuItem item : db.getAllMenu()) {
            content.addView(adminMenuCard(item));
        }
    }

    /** Session timings + manager override (auto / force open / close early). */
    private View orderingControlCard() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.text(this, "⏰ Ordering control", 17, Ui.DARK, true));
        card.addView(Ui.spacer(this, 6));
        for (String session : DBHelper.SESSIONS) {
            boolean open = db.isSessionOpenNow(session);
            card.addView(Ui.text(this,
                    (open ? "🟢 " : "⚪ ") + session + "  •  " + DBHelper.sessionTimingText(session),
                    14, open ? Ui.GREEN : Ui.GREY, open));
        }
        card.addView(Ui.spacer(this, 12));
        String override = db.orderingOverride();
        LinearLayout row = Ui.row(this);
        row.addView(overrideBtn("Auto (timings)", "auto", override));
        row.addView(overrideBtn("Close now", "closed", override));
        card.addView(row);
        card.addView(Ui.spacer(this, 8));
        card.addView(Ui.text(this, "Or open one session now:", 13, Ui.GREY, true));
        card.addView(Ui.spacer(this, 6));
        LinearLayout openRow = Ui.row(this);
        openRow.addView(overrideBtn("🌅 Breakfast", "open:Breakfast", override));
        openRow.addView(overrideBtn("🍛 Lunch", "open:Lunch", override));
        openRow.addView(overrideBtn("🍩 Snacks", "open:Snacks", override));
        card.addView(openRow);
        card.addView(Ui.spacer(this, 8));
        card.addView(Ui.text(this,
                "Auto follows canteen timings. Opening a session forces only that " +
                "one session open (useful for demo/testing at any time). " +
                "Close now stops ordering early.",
                12, Ui.GREY, false));
        return card;
    }

    private TextView overrideBtn(String label, String value, String current) {
        boolean selected = value.equals(current);
        TextView b = Ui.text(this, label, 12, selected ? Ui.WHITE : Ui.DARK, true);
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setGravity(Gravity.CENTER);
        b.setBackground(selected ? Ui.rounded(Ui.PRIMARY, 10, this)
                : Ui.roundedStroke(Ui.WHITE, Color.parseColor("#E0E0E6"), 10, this));
        b.setPadding(Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> {
            db.setOrderingOverride(value, error -> afterWrite(
                    error == null ? "Ordering: " + label : null, error));
            refresh();
        });
        return b;
    }

    /** Veg / Non-veg picker used in add and edit item. */
    private Spinner vegSpinner(boolean isVeg) {
        Spinner sp = new Spinner(this);
        sp.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"🟢 Veg", "🔴 Non-veg"}));
        sp.setSelection(isVeg ? 0 : 1);
        sp.setBackground(Ui.roundedStroke(Ui.LIGHT, Color.parseColor("#E0E0E6"), 12, this));
        sp.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        return sp;
    }

    private EditText input(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setTextSize(15);
        e.setBackground(Ui.roundedStroke(Ui.LIGHT, Color.parseColor("#E0E0E6"), 12, this));
        e.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        return e;
    }

    private View adminMenuCard(DBHelper.MenuItem item) {
        LinearLayout card = Ui.card(this);
        LinearLayout row = Ui.row(this);
        row.addView(Ui.foodImage(this, item, 84, 84));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        ilp.setMargins(Ui.dp(this, 14), 0, 0, 0);
        info.setLayoutParams(ilp);
        info.addView(Ui.text(this, item.name, 16, Ui.DARK, true));
        info.addView(Ui.text(this, item.session + " • " + Ui.rupees(item.price) + " • " + (item.isVeg ? "🟢 Veg" : "🔴 Non-veg"), 13, Ui.GREY, false));
        info.addView(Ui.spacer(this, 6));
        if (item.stock <= 0)
            info.addView(Ui.pill(this, "SOLD OUT", Color.parseColor("#FDE8E8"), Ui.PRIMARY));
        else
            info.addView(Ui.pill(this, item.stock + " left", Color.parseColor("#E6F4EA"), Ui.GREEN));
        row.addView(info);
        card.addView(row);
        card.addView(Ui.spacer(this, 10));

        LinearLayout actions = Ui.row(this);
        actions.addView(smallBtn("−1", Ui.GREY, v -> db.changeStock(item.id, -1,
                error -> afterWrite(null, error))));
        // Tap the stock number to type an exact value (1, 2, 3, 4...)
        TextView stockNum = Ui.text(this, String.valueOf(item.stock), 16, Ui.DARK, true);
        stockNum.setGravity(Gravity.CENTER);
        stockNum.setBackground(Ui.roundedStroke(Ui.LIGHT, Color.parseColor("#E0E0E6"), 10, this));
        stockNum.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        slp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
        stockNum.setLayoutParams(slp);
        stockNum.setOnClickListener(v -> editStock(item));
        actions.addView(stockNum);
        actions.addView(smallBtn("+1", Ui.GREEN, v -> db.changeStock(item.id, 1,
                error -> afterWrite(null, error))));
        card.addView(actions);
        card.addView(Ui.spacer(this, 8));

        LinearLayout actions2 = Ui.row(this);
        actions2.addView(smallBtn("📷 Photo", Ui.ORANGE, v -> pickImage(item.id)));
        actions2.addView(smallBtn("✏️ Edit", Color.parseColor("#2563EB"), v -> editItem(item)));
        actions2.addView(smallBtn("Delete", Ui.PRIMARY, v -> {
            dialogOpen = true;
            new AlertDialog.Builder(this)
                    .setTitle("Remove " + item.name + "?")
                    .setMessage("It will disappear from the student menu.")
                    .setPositiveButton("Remove", (d, w) -> {
                        dialogOpen = false;
                        db.deleteMenuItem(item.id, error -> afterWrite(
                                error == null ? item.name + " removed" : null, error));
                    })
                    .setNegativeButton("Cancel", (d, w) -> dialogOpen = false)
                    .setOnCancelListener(d -> dialogOpen = false)
                    .show();
        }));
        card.addView(actions2);
        return card;
    }

    private TextView smallBtn(String label, int color, View.OnClickListener click) {
        TextView b = Ui.text(this, label, 13, color, true);
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.roundedStroke(Ui.WHITE, color, 10, this));
        b.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        return b;
    }

    /** Type an exact stock number instead of tapping +1 many times. */
    private void editStock(DBHelper.MenuItem item) {
        EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setText(String.valueOf(item.stock));
        input.setSelection(input.getText().length());
        input.setHint("Stock, e.g. 25");
        int pad = Ui.dp(this, 20);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(pad, Ui.dp(this, 8), pad, 0);
        box.addView(input);
        dialogOpen = true;
        new AlertDialog.Builder(this)
                .setTitle("Set stock for " + item.name)
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    dialogOpen = false;
                    try {
                        int value = Integer.parseInt(input.getText().toString().trim());
                        db.setStock(item.id, value, error -> afterWrite(null, error));
                    } catch (NumberFormatException e) {
                        toast("Enter a number like 1, 2, 3, 4");
                    }
                })
                .setNegativeButton("Cancel", (d, w) -> dialogOpen = false)
                .setOnCancelListener(d -> dialogOpen = false)
                .show();
    }

    /** Edit an existing item's name and price (session/stock/photo stay). */
    private void editItem(DBHelper.MenuItem item) {
        int pad = Ui.dp(this, 20);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, Ui.dp(this, 8), pad, 0);

        EditText etEditName = new EditText(this);
        etEditName.setHint("Item name");
        etEditName.setSingleLine(true);
        etEditName.setText(item.name);
        etEditName.setSelection(etEditName.getText().length());
        box.addView(etEditName);
        box.addView(Ui.spacer(this, 10));

        EditText etEditPrice = new EditText(this);
        etEditPrice.setHint("Price in ₹, e.g. 90");
        etEditPrice.setSingleLine(true);
        etEditPrice.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        // Show 90 instead of 90.0 for whole-rupee prices
        etEditPrice.setText(item.price == Math.floor(item.price)
                ? String.valueOf((long) item.price)
                : String.valueOf(item.price));
        box.addView(etEditPrice);
        box.addView(Ui.spacer(this, 10));
        Spinner spEditVeg = vegSpinner(item.isVeg);
        box.addView(spEditVeg);
        box.addView(Ui.spacer(this, 8));
        box.addView(Ui.text(this,
                item.session + " • stock and photo stay the same. " +
                "Orders already placed keep their old name and price.",
                12, Ui.GREY, false));

        dialogOpen = true;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Edit item")
                .setView(box)
                .setPositiveButton("Save", null) // handled below so invalid input keeps dialog open
                .setNegativeButton("Cancel", (d, w) -> dialogOpen = false)
                .setOnCancelListener(d -> dialogOpen = false)
                .create();
        dialog.setOnShowListener(d -> dialog
                .getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String name = etEditName.getText().toString().trim();
                    String priceText = etEditPrice.getText().toString().trim();
                    if (name.isEmpty()) {
                        toast("Item name cannot be empty");
                        return;
                    }
                    double price;
                    try {
                        price = Double.parseDouble(priceText);
                    } catch (NumberFormatException e) {
                        toast("Enter a valid price, e.g. 90");
                        return;
                    }
                    if (price <= 0) {
                        toast("Price must be more than ₹0");
                        return;
                    }
                    dialogOpen = false;
                    dialog.dismiss();
                    db.updateMenuItem(item.id, name, price,
                            spEditVeg.getSelectedItemPosition() == 0,
                            error -> afterWrite(error == null ? name + " updated ✓" : null, error));
                }));
        dialog.show();
    }

    private void addItem() {
        String name = etName.getText().toString().trim();
        String priceText = etPrice.getText().toString().trim();
        String stockText = etStock.getText().toString().trim();
        if (name.isEmpty() || priceText.isEmpty() || stockText.isEmpty()) {
            toast("Fill name, price and stock");
            return;
        }
        try {
            double price = Double.parseDouble(priceText);
            int stock = Integer.parseInt(stockText);
            String photo = pendingPhotoBase64;
            pendingPhotoBase64 = null;
            addFormExpanded = false;
            db.addMenuItem(name, price, (String) spSession.getSelectedItem(),
                    stock, photo, spVeg.getSelectedItemPosition() == 0,
                    error -> afterWrite(error == null ? name + " added to menu 🎉" : null, error));
            refresh();
        } catch (NumberFormatException e) {
            toast("Price and stock must be numbers");
        }
    }

    // ---------------- Photo picking ----------------

    private void pickImage(String itemId) {
        imageForItemId = itemId;
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(Intent.createChooser(intent, "Choose food photo"), PICK_IMAGE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_IMAGE || resultCode != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null) return;
        final String targetItemId = imageForItemId;
        imageForItemId = null;
        toast("Processing photo…");
        new Thread(() -> {
            String base64 = encodePhoto(uri);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (base64 == null) {
                    toast("Could not load that photo");
                    return;
                }
                if (targetItemId != null) {
                    db.updateMenuPhoto(targetItemId, base64,
                            error -> afterWrite(error == null ? "Photo updated ✓" : null, error));
                } else {
                    pendingPhotoBase64 = base64;
                    toast("Photo selected ✓");
                    refresh();
                }
            });
        }).start();
    }

    /**
     * Compress the chosen photo to a small JPEG (max ~400px, quality 60)
     * and base64-encode it for Firestore. Keeps the menu document far
     * below the 1 MB limit and syncs the photo to every phone.
     */
    private String encodePhoto(Uri uri) {
        try {
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(in, null, o);
            in.close();
            int sample = 1;
            while (o.outWidth / sample > 800 || o.outHeight / sample > 800) sample *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            in = getContentResolver().openInputStream(uri);
            Bitmap bmp = BitmapFactory.decodeStream(in, null, o);
            if (in != null) in.close();
            if (bmp == null) return null;
            int max = 400;
            if (bmp.getWidth() > max || bmp.getHeight() > max) {
                float scale = Math.min((float) max / bmp.getWidth(),
                        (float) max / bmp.getHeight());
                bmp = Bitmap.createScaledBitmap(bmp,
                        Math.max(1, Math.round(bmp.getWidth() * scale)),
                        Math.max(1, Math.round(bmp.getHeight() * scale)), true);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, 60, out);
            return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------- Orders tab ----------------

    private void renderOrdersTab() {
        content.removeAllViews();

        // ---- Kitchen prep summary: what to cook, across Pending orders ----
        LinearLayout prep = Ui.card(this);
        prep.addView(Ui.text(this, "👨‍🍳 To prepare (pending orders)", 16, Ui.DARK, true));
        prep.addView(Ui.spacer(this, 6));
        List<DBHelper.ItemSale> summary = db.prepSummary();
        if (summary.isEmpty()) {
            prep.addView(Ui.text(this,
                    "Nothing to prepare right now. New student orders will appear here automatically.",
                    13, Ui.GREY, false));
        } else {
            StringBuilder sb = new StringBuilder();
            for (DBHelper.ItemSale item : summary) {
                if (sb.length() > 0) sb.append("   •   ");
                sb.append(item.qty).append("× ").append(item.name);
            }
            prep.addView(Ui.text(this, sb.toString(), 15, Ui.ORANGE, true));
        }
        content.addView(prep);

        // ---- Pickup-code / student search ----
        EditText searchBox = input("Search pickup code (e.g. 903) or student name…");
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 4));
        searchBox.setLayoutParams(slp);
        searchBox.setText(orderSearch);
        searchBox.setSelection(searchBox.getText().length());
        searchBox.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                orderSearch = s.toString().trim().toLowerCase();
                renderOrderGroups();
            }
            public void afterTextChanged(android.text.Editable s) {}
        });
        content.addView(searchBox);

        ordersListBox = new LinearLayout(this);
        ordersListBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(ordersListBox);
        renderOrderGroups();
    }

    /** Orders grouped for rush hour: Pending (oldest first, matching the
     *  student's queue position), then Ready, then Finished. */
    private void renderOrderGroups() {
        if (ordersListBox == null) return;
        ordersListBox.removeAllViews();
        List<DBHelper.Order> pending = new ArrayList<>();
        List<DBHelper.Order> ready = new ArrayList<>();
        List<DBHelper.Order> finished = new ArrayList<>();
        for (DBHelper.Order o : db.getAllOrders()) { // newest first
            if (!matchesSearch(o)) continue;
            if (DBHelper.STATUS_PENDING.equals(o.status)) pending.add(o);
            else if (DBHelper.STATUS_READY.equals(o.status)) ready.add(o);
            else finished.add(o);
        }
        Collections.reverse(pending); // oldest first = front of queue
        Collections.reverse(ready);

        if (pending.isEmpty() && ready.isEmpty() && finished.isEmpty()) {
            TextView empty = Ui.text(this, orderSearch.isEmpty()
                    ? "No orders yet 🧾\nStudent orders will show here, grouped by status."
                    : "No order matches \"" + orderSearch + "\" 🔍\nTry the pickup-code number, e.g. 903.",
                    15, Ui.GREY, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(Ui.dp(this, 20), Ui.dp(this, 36), Ui.dp(this, 20), Ui.dp(this, 36));
            ordersListBox.addView(empty);
            return;
        }
        addOrderGroup("🕐 Pending — to prepare", pending);
        addOrderGroup("✅ Ready — waiting for pickup", ready);
        addOrderGroup("🏁 Finished — collected / cancelled / no-show", finished);
    }

    private boolean matchesSearch(DBHelper.Order o) {
        if (orderSearch.isEmpty()) return true;
        String code = o.code == null ? "" : o.code.toLowerCase();
        String digits = code.replaceAll("[^0-9]", "");
        String name = o.studentName == null ? "" : o.studentName.toLowerCase();
        return code.contains(orderSearch) || digits.contains(orderSearch)
                || name.contains(orderSearch);
    }

    private void addOrderGroup(String title, List<DBHelper.Order> orders) {
        if (orders.isEmpty()) return;
        TextView heading = Ui.text(this, title + "  (" + orders.size() + ")", 16, Ui.DARK, true);
        heading.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 2));
        ordersListBox.addView(heading);
        for (DBHelper.Order o : orders) ordersListBox.addView(orderCard(o));
    }

    private View orderCard(DBHelper.Order o) {
        LinearLayout card = Ui.card(this);
        LinearLayout top = Ui.row(this);
        TextView code = Ui.text(this, o.code + "  •  " + o.studentName, 16, Ui.DARK, true);
        code.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        top.addView(code);
        int sc = Ui.statusColor(o.status);
        top.addView(Ui.pill(this, o.status,
                Color.argb(30, Color.red(sc), Color.green(sc), Color.blue(sc)), sc));
        card.addView(top);
        card.addView(Ui.spacer(this, 4));
        card.addView(Ui.text(this, o.itemsText, 14, Ui.GREY, false));
        card.addView(Ui.text(this, o.session + " • " + o.createdAt + " • " + Ui.rupees(o.total),
                13, Ui.GREY, false));
        if (o.paymentStatus != null && !o.paymentStatus.isEmpty()) {
            boolean refunded = "Refunded (Test)".equals(o.paymentStatus);
            card.addView(Ui.spacer(this, 6));
            LinearLayout payRow = Ui.row(this);
            payRow.addView(Ui.pill(this, refunded ? "↩️ Refunded (Test)" : "Paid ✓ (Test)",
                    refunded ? Color.parseColor("#FFF1E0") : Color.parseColor("#E6F4EA"),
                    refunded ? Ui.ORANGE : Ui.GREEN));
            TextView payDetail = Ui.text(this, "  " + o.paymentMethod
                    + (o.paymentId.isEmpty() ? "" : " • " + o.paymentId), 12, Ui.GREY, false);
            payDetail.setSingleLine(true);
            payDetail.setEllipsize(android.text.TextUtils.TruncateAt.END);
            payRow.addView(payDetail);
            card.addView(payRow);
        }

        if (DBHelper.STATUS_PENDING.equals(o.status)) {
            card.addView(Ui.spacer(this, 10));
            TextView ready = actionBtn("Mark Ready ✓", Ui.GREEN);
            ready.setOnClickListener(v -> db.updateOrderStatus(o.id,
                    DBHelper.STATUS_READY, error -> afterWrite(error == null
                            ? o.code + " is Ready — student timeline updated ✓" : null, error)));
            card.addView(ready);
        } else if (DBHelper.STATUS_READY.equals(o.status)) {
            card.addView(Ui.spacer(this, 10));
            LinearLayout actions = Ui.row(this);
            TextView collected = actionBtn("Mark Collected ✓", Ui.GREEN);
            collected.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            collected.setOnClickListener(v -> db.updateOrderStatus(o.id,
                    DBHelper.STATUS_COLLECTED, error -> afterWrite(error == null
                            ? o.code + " collected ✓ (already paid, test mode)" : null, error)));
            actions.addView(collected);
            TextView noShow = actionBtn("No-show", Ui.PRIMARY);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            nlp.setMargins(Ui.dp(this, 10), 0, 0, 0);
            noShow.setLayoutParams(nlp);
            noShow.setOnClickListener(v -> {
                dialogOpen = true;
                new AlertDialog.Builder(this)
                        .setTitle("Mark as no-show?")
                        .setMessage(o.studentName + " gets a strike. " +
                                "2nd strike blocks ordering 3 days, 3rd blocks 7 days. " +
                                "Food counts as wastage.")
                        .setPositiveButton("Mark no-show", (d, w) -> {
                            dialogOpen = false;
                            db.markNoShow(o, error -> afterWrite(error == null
                                    ? o.studentName + " marked no-show (strike added)" : null, error));
                        })
                        .setNegativeButton("Cancel", (d, w) -> dialogOpen = false)
                        .setOnCancelListener(d -> dialogOpen = false)
                        .show();
            });
            actions.addView(noShow);
            card.addView(actions);
        }
        return card;
    }

    private TextView actionBtn(String label, int color) {
        TextView b = Ui.text(this, label, 14, Ui.WHITE, true);
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.rounded(color, 12, this));
        b.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        return b;
    }

    // ---------------- Report tab ----------------

    private void renderReportTab() {
        content.removeAllViews();

        double sales = db.totalSales();
        int collected = db.countOrdersByStatus(DBHelper.STATUS_COLLECTED);
        int pending = db.countOrdersByStatus(DBHelper.STATUS_PENDING);
        int ready = db.countOrdersByStatus(DBHelper.STATUS_READY);
        int cancelled = db.countOrdersByStatus(DBHelper.STATUS_CANCELLED);
        int noShow = db.countOrdersByStatus(DBHelper.STATUS_NOSHOW);

        // ---- Big sales hero card ----
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setBackground(Ui.headerGradient());
        hero.setPadding(Ui.dp(this, 20), Ui.dp(this, 20), Ui.dp(this, 20), Ui.dp(this, 20));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.setMargins(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 6));
        hero.setLayoutParams(hlp);
        hero.setElevation(Ui.dp(this, 4));
        hero.addView(Ui.text(this, "💰  Total sales today", 14,
                Color.parseColor("#FFE9E9"), true));
        hero.addView(Ui.text(this, Ui.rupees(sales), 38, Ui.WHITE, true));
        String avg = collected > 0 ? Ui.rupees(sales / collected) : Ui.rupees(0);
        hero.addView(Ui.text(this, collected + " collected orders  •  " + avg + " average order",
                13, Color.parseColor("#FFE9E9"), false));
        content.addView(hero);

        // ---- Quick stat boxes ----
        LinearLayout stats = Ui.row(this);
        stats.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 16), 0);
        stats.addView(statBox(String.valueOf(pending + ready), "Active orders", Ui.ORANGE));
        stats.addView(statBox(String.valueOf(collected), "Collected", Ui.GREEN));
        stats.addView(statBox(String.valueOf(noShow), "No-shows", Ui.PRIMARY));
        content.addView(stats);

        // ---- Session-wise sales with bars ----
        LinearLayout sessionCard = Ui.card(this);
        sessionCard.addView(Ui.text(this, "Sales by session", 17, Ui.DARK, true));
        sessionCard.addView(Ui.spacer(this, 12));
        double maxSales = 1;
        for (String session : DBHelper.SESSIONS)
            maxSales = Math.max(maxSales, db.salesForSession(session));
        String[] icons = {"🌅", "🍛", "🍩"};
        int[] barColors = {Ui.ORANGE, Ui.PRIMARY, Color.parseColor("#7C3AED")};
        for (int i = 0; i < DBHelper.SESSIONS.length; i++) {
            String session = DBHelper.SESSIONS[i];
            double v = db.salesForSession(session);
            LinearLayout row = Ui.row(this);
            TextView label = Ui.text(this, icons[i] + " " + session, 14, Ui.DARK, true);
            label.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 110),
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            row.addView(label);
            TextView value = Ui.text(this,
                    Ui.rupees(v) + "  •  " + db.ordersForSession(session) + " orders",
                    13, Ui.GREY, false);
            value.setGravity(Gravity.END);
            value.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            row.addView(value);
            sessionCard.addView(row);
            sessionCard.addView(Ui.spacer(this, 6));
            sessionCard.addView(bar(v / maxSales, barColors[i]));
            sessionCard.addView(Ui.spacer(this, 14));
        }
        content.addView(sessionCard);

        // ---- Item-wise sales (collected & paid only, like the totals above) ----
        LinearLayout itemCard = Ui.card(this);
        itemCard.addView(Ui.text(this, "Item-wise sales", 17, Ui.DARK, true));
        itemCard.addView(Ui.spacer(this, 4));
        itemCard.addView(Ui.text(this, "Quantity sold and revenue per item • Collected & Paid orders only",
                12, Ui.GREY, false));
        itemCard.addView(Ui.spacer(this, 10));
        List<DBHelper.ItemSale> itemSales = db.itemWiseSales();
        if (itemSales.isEmpty()) {
            itemCard.addView(Ui.text(this,
                    "No collected orders yet 🧾\nItem sales will appear here once an order is Collected & Paid.",
                    14, Ui.GREY, false));
        } else {
            double maxRevenue = 1;
            for (DBHelper.ItemSale s : itemSales)
                maxRevenue = Math.max(maxRevenue, s.revenue);
            for (DBHelper.ItemSale s : itemSales) {
                LinearLayout row = Ui.row(this);
                TextView name = Ui.text(this, s.name, 14, Ui.DARK, false);
                name.setLayoutParams(new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                row.addView(name);
                TextView value = Ui.text(this,
                        "×" + s.qty + " sold  •  " + Ui.rupees(s.revenue),
                        13, Ui.GREY, true);
                value.setGravity(Gravity.END);
                row.addView(value);
                itemCard.addView(row);
                itemCard.addView(Ui.spacer(this, 6));
                itemCard.addView(bar(s.revenue / maxRevenue, Ui.GREEN));
                itemCard.addView(Ui.spacer(this, 12));
            }
        }
        content.addView(itemCard);

        // ---- Order status breakdown ----
        LinearLayout statusCard = Ui.card(this);
        statusCard.addView(Ui.text(this, "Orders by status", 17, Ui.DARK, true));
        statusCard.addView(Ui.spacer(this, 10));
        statusCard.addView(statusRow("🕐 Pending", pending, Ui.ORANGE));
        statusCard.addView(statusRow("✅ Ready for pickup", ready, Ui.GREEN));
        statusCard.addView(statusRow("💰 Collected & Paid", collected, Color.parseColor("#2563EB")));
        statusCard.addView(statusRow("❌ Cancelled", cancelled, Ui.GREY));
        statusCard.addView(statusRow("🚫 No-show (wastage)", noShow, Ui.PRIMARY));
        statusCard.addView(statusRow("💳 Paid (test) orders today",
                db.countPaidTestToday(), Ui.GREEN));
        content.addView(statusCard);

        // ---- Leftover stock ----
        LinearLayout stockCard = Ui.card(this);
        stockCard.addView(Ui.text(this, "Leftover stock", 17, Ui.DARK, true));
        stockCard.addView(Ui.spacer(this, 10));
        for (DBHelper.MenuItem item : db.getAllMenu()) {
            LinearLayout row = Ui.row(this);
            row.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 5));
            TextView name = Ui.text(this,
                    (item.emoji == null ? "🍽️" : item.emoji) + "  " + item.name,
                    14, Ui.DARK, false);
            name.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            row.addView(name);
            if (item.stock <= 0) {
                row.addView(Ui.pill(this, "SOLD OUT", Color.parseColor("#FDE8E8"), Ui.PRIMARY));
            } else if (item.stock <= 10) {
                row.addView(Ui.pill(this, item.stock + " left ⚠️",
                        Color.parseColor("#FFF1E0"), Ui.ORANGE));
            } else {
                row.addView(Ui.pill(this, item.stock + " left",
                        Color.parseColor("#E6F4EA"), Ui.GREEN));
            }
            stockCard.addView(row);
        }
        content.addView(stockCard);
    }

    /** Horizontal progress bar, fraction 0..1. */
    private View bar(double fraction, int color) {
        LinearLayout track = new LinearLayout(this);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(Ui.rounded(Color.parseColor("#EEEEF2"), 8, this));
        track.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 12)));
        View fill = new View(this);
        fill.setBackground(Ui.rounded(color, 8, this));
        float f = (float) Math.max(0.02, Math.min(1.0, fraction));
        fill.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, f));
        View rest = new View(this);
        rest.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f - f));
        track.addView(fill);
        track.addView(rest);
        return track;
    }

    private View statusRow(String label, int count, int color) {
        LinearLayout row = Ui.row(this);
        row.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        TextView l = Ui.text(this, label, 14, Ui.DARK, false);
        l.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.addView(l);
        row.addView(Ui.pill(this, String.valueOf(count),
                Color.argb(30, Color.red(color), Color.green(color), Color.blue(color)), color));
        return row;
    }

    private View statBox(String value, String label, int color) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackground(Ui.roundedStroke(Ui.WHITE, Color.parseColor("#E8E8EC"), 16, this));
        box.setPadding(Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lp.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), Ui.dp(this, 6));
        box.setLayoutParams(lp);
        box.addView(Ui.text(this, value, 22, color, true));
        box.addView(Ui.text(this, label, 12, Ui.GREY, false));
        return box;
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }
}
