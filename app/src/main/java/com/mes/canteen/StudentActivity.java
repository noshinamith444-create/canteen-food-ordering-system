package com.mes.canteen;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import android.os.Handler;
import android.os.Looper;

import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Student home: Zomato/Swiggy-style menu cards with photos,
 * session chips, search, ADD/stepper buttons, sticky cart bar
 * and order tracking with pickup code.
 */
public class StudentActivity extends Activity {

    // Max portions of one item per order: enough to order for a
    // small friend group, still limits fake bookings / stock drain.
    static final int MAX_QTY_PER_ITEM = 4;

    private DBHelper db;
    private String userId;
    private String userName, userEmail;
    private final Handler poller = new Handler(Looper.getMainLooper());
    private boolean polling = false;
    private boolean dialogOpen = false;
    private boolean placingOrder = false;
    // Test-mode checkout state (v5.1)
    private AlertDialog checkoutDialog;
    private LinearLayout checkoutBox;
    private boolean processingPayment = false;
    private String payMethod = "UPI";
    private String selectedBank = "SBI";
    private String savedUpi = "success@oktest";
    private String savedCardNo = "", savedCardExpiry = "", savedCardCvv = "", savedCardName = "";
    private String session;
    private String search = "";
    private final Map<String, Integer> cart = new HashMap<>();
    private LinearLayout root, menuBox, ordersBox, chipsBox, bannerBox, filterBox;
    private LinearLayout menuTabBox, ordersTabBox, bottomNavBox;
    private String activeTab = "Menu";
    private String vegFilter = "All"; // All / Veg / Non-veg
    private TextView cartText;
    private Button cartButton;
    private FrameLayout cartBar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        db = new DBHelper();
        userId = getIntent().getStringExtra("user_id");
        userName = getIntent().getStringExtra("user_name");
        userEmail = getIntent().getStringExtra("user_email");
        session = sessionForNow();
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
        if (checkoutDialog != null && checkoutDialog.isShowing()) {
            checkoutDialog.dismiss();
        }
    }

    /** Refresh menu/stock/orders from Firestore (multi-phone sync). */
    private void loadFromCloud(boolean first) {
        db.loadAll(error -> {
            if (isFinishing() || isDestroyed()) return;
            if (error != null) {
                if (first || !db.loadedOnce)
                    toast("Could not load from server: " + error);
                return; // keep showing last data
            }
            // If the manager opened a session, follow it on first load
            if (first) {
                String open = db.openSessionNow();
                if (open != null) session = open;
            }
            if (!dialogOpen) refresh();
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

    private String sessionForNow() {
        String open = db.openSessionNow();
        if (open != null) return open;
        // Canteen closed: show the next session that will open
        Calendar cal = Calendar.getInstance();
        int now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        for (String s : DBHelper.SESSIONS) {
            if (now < DBHelper.sessionWindow(s)[0]) return s;
        }
        return "Breakfast";
    }

    private void buildUi() {
        FrameLayout outer = new FrameLayout(this);
        outer.setBackgroundColor(Ui.LIGHT);

        ScrollView scroll = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, 0, 0, Ui.dp(this, 152));
        scroll.addView(root);
        outer.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- Header (Midnight-Teal curved dining header) ----
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable hBg = Ui.headerGradient();
        float r = Ui.dp(this, 28);
        hBg.setCornerRadii(new float[]{0, 0, 0, 0, r, r, r, r});
        header.setBackground(hBg);
        header.setElevation(Ui.dp(this, 4));
        header.setPadding(Ui.dp(this, 20), Ui.dp(this, 24), Ui.dp(this, 20), Ui.dp(this, 20));

        LinearLayout topRow = Ui.row(this);
        String displayName = (userName == null || userName.trim().isEmpty()) ? "Student" : userName.trim();
        String initial = displayName.substring(0, 1).toUpperCase(java.util.Locale.US);

        LinearLayout profileBtn = Ui.row(this);
        profileBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        profileBtn.setPadding(0, Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 2));

        TextView avatar = Ui.text(this, initial, 17, Ui.WHITE, true);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(Ui.rounded(Ui.PRIMARY, 20, this));
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40));
        avLp.setMargins(0, 0, Ui.dp(this, 12), 0);
        avatar.setLayoutParams(avLp);
        profileBtn.addView(avatar);

        LinearLayout greetCol = new LinearLayout(this);
        greetCol.setOrientation(LinearLayout.VERTICAL);
        greetCol.addView(Ui.text(this, "Hi, " + displayName + "  ▾", 18, Ui.WHITE, true));
        greetCol.addView(Ui.text(this, "MES Canteen • Test Mode", 11, Color.parseColor("#99F6E4"), false));
        profileBtn.addView(greetCol);

        profileBtn.setOnClickListener(v -> showProfileDropdown(profileBtn));
        topRow.addView(profileBtn);

        TextView logout = Ui.text(this, "Logout", 12, Ui.WHITE, true);
        logout.setBackground(Ui.rounded(Color.parseColor("#26FFFFFF"), 20, this));
        logout.setPadding(Ui.dp(this, 13), Ui.dp(this, 7), Ui.dp(this, 13), Ui.dp(this, 7));
        logout.setOnClickListener(v -> {
            Firebase.clearSession();
            startActivity(new Intent(this, MainActivity.class));
            finish();
        });
        topRow.addView(logout);
        header.addView(topRow);
        header.addView(Ui.spacer(this, 14));

        EditText searchBox = new EditText(this);
        searchBox.setHint("🔍  Search biriyani, dosa, samosa…");
        searchBox.setSingleLine(true);
        searchBox.setTextSize(14);
        searchBox.setTextColor(Ui.DARK);
        searchBox.setHintTextColor(Color.parseColor("#94A3B8"));
        searchBox.setBackground(Ui.rounded(Ui.WHITE, 16, this));
        searchBox.setElevation(Ui.dp(this, 3));
        searchBox.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        searchBox.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                search = s.toString().trim().toLowerCase();
                if (!search.isEmpty() && !"Menu".equals(activeTab)) {
                    activeTab = "Menu";
                    refresh();
                } else {
                    renderMenu();
                }
            }
            public void afterTextChanged(Editable s) {}
        });
        header.addView(searchBox);
        root.addView(header);

        // ---- Menu Tab Container ----
        menuTabBox = new LinearLayout(this);
        menuTabBox.setOrientation(LinearLayout.VERTICAL);

        chipsBox = Ui.row(this);
        chipsBox.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 4));
        menuTabBox.addView(chipsBox);

        filterBox = Ui.row(this);
        filterBox.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 2));
        menuTabBox.addView(filterBox);

        bannerBox = new LinearLayout(this);
        bannerBox.setOrientation(LinearLayout.VERTICAL);
        menuTabBox.addView(bannerBox);

        menuBox = new LinearLayout(this);
        menuBox.setOrientation(LinearLayout.VERTICAL);
        menuTabBox.addView(menuBox);
        root.addView(menuTabBox);

        // ---- Orders Tab Container ----
        ordersTabBox = new LinearLayout(this);
        ordersTabBox.setOrientation(LinearLayout.VERTICAL);
        TextView ordersTitle = Ui.text(this, "Your Orders & Pickup Codes", 18, Ui.DARK, true);
        ordersTitle.setPadding(Ui.dp(this, 18), Ui.dp(this, 18), Ui.dp(this, 18), Ui.dp(this, 6));
        ordersTabBox.addView(ordersTitle);

        ordersBox = new LinearLayout(this);
        ordersBox.setOrientation(LinearLayout.VERTICAL);
        ordersTabBox.addView(ordersBox);
        root.addView(ordersTabBox);

        // ---- Sticky cart bar (sits above bottom nav) ----
        cartBar = new FrameLayout(this);
        cartBar.setBackground(Ui.rounded(Ui.DARK, 18, this));
        cartBar.setElevation(Ui.dp(this, 10));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 64));
        clp.gravity = Gravity.BOTTOM;
        clp.setMargins(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, 74));
        cartBar.setLayoutParams(clp);

        LinearLayout cartRow = Ui.row(this);
        cartRow.setPadding(Ui.dp(this, 18), 0, Ui.dp(this, 12), 0);
        cartText = Ui.text(this, "", 14, Ui.WHITE, true);
        cartText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        cartRow.addView(cartText);
        cartButton = new Button(this);
        cartButton.setText("Pay →");
        cartButton.setTextColor(Ui.WHITE);
        cartButton.setAllCaps(false);
        cartButton.setBackground(Ui.rounded(Ui.PRIMARY, 12, this));
        cartButton.setOnClickListener(v -> confirmOrder());
        cartRow.addView(cartButton);
        cartBar.addView(cartRow);
        cartBar.setVisibility(View.GONE);
        outer.addView(cartBar);

        // ---- Bottom Navigation Bar ----
        bottomNavBox = Ui.row(this);
        bottomNavBox.setBackgroundColor(Ui.WHITE);
        bottomNavBox.setElevation(Ui.dp(this, 12));
        bottomNavBox.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 62));
        nlp.gravity = Gravity.BOTTOM;
        outer.addView(bottomNavBox, nlp);

        setContentView(outer);
    }

    private void showProfileDropdown(View anchor) {
        if (isFinishing() || isDestroyed()) return;
        FrameLayout wrapper = new FrameLayout(this);
        wrapper.setPadding(Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 10));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.roundedStroke(Ui.WHITE, Color.parseColor("#CBD5E1"), 16, this));
        card.setElevation(Ui.dp(this, 10));
        card.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        card.setMinimumWidth(Ui.dp(this, 210));
        wrapper.addView(card);

        final android.widget.PopupWindow popup = new android.widget.PopupWindow(
                wrapper,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                true);
        popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        popup.setElevation(Ui.dp(this, 10));

        String[] labels = {"👤  Profile & Settings", "🧾  My Orders", "🚪  Logout"};
        int[] colors = {Ui.DARK, Ui.DARK, Color.parseColor("#DC2626")};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            if (i > 0) {
                View div = new View(this);
                div.setBackgroundColor(Color.parseColor("#F1F5F9"));
                card.addView(div, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 1)));
            }
            TextView item = Ui.text(this, labels[i], 14, colors[i], true);
            item.setPadding(Ui.dp(this, 18), Ui.dp(this, 13), Ui.dp(this, 22), Ui.dp(this, 13));
            item.setOnClickListener(v -> {
                popup.dismiss();
                if (idx == 0) {
                    showSettings();
                } else if (idx == 1) {
                    activeTab = "Orders";
                    refresh();
                } else {
                    Firebase.clearSession();
                    startActivity(new Intent(this, MainActivity.class));
                    finish();
                }
            });
            card.addView(item);
        }
        popup.showAsDropDown(anchor, 0, Ui.dp(this, 8));
    }

    private void refresh() {
        boolean isMenu = "Menu".equals(activeTab);
        menuTabBox.setVisibility(isMenu ? View.VISIBLE : View.GONE);
        ordersTabBox.setVisibility(isMenu ? View.GONE : View.VISIBLE);
        renderBottomNav();
        renderBanner();
        renderChips();
        renderFilters();
        renderMenu();
        renderOrders();
        renderCartBar();
    }

    private void renderBottomNav() {
        bottomNavBox.removeAllViews();
        int activeOrders = 0;
        for (DBHelper.Order o : db.getOrdersForUser(userId)) {
            if (DBHelper.STATUS_PENDING.equals(o.status) || DBHelper.STATUS_READY.equals(o.status))
                activeOrders++;
        }
        String[] labels = {"🍽️  Menu", activeOrders > 0 ? "🧾  Orders (" + activeOrders + ")" : "🧾  Orders"};
        String[] keys = {"Menu", "Orders"};
        for (int i = 0; i < 2; i++) {
            final String key = keys[i];
            boolean sel = key.equals(activeTab);
            TextView tabBtn = Ui.text(this, labels[i], 14, sel ? Ui.PRIMARY : Ui.GREY, sel);
            tabBtn.setGravity(Gravity.CENTER);
            tabBtn.setBackground(sel ? Ui.rounded(Color.parseColor("#F0FDFA"), 14, this) : null);
            tabBtn.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            lp.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
            tabBtn.setLayoutParams(lp);
            tabBtn.setOnClickListener(v -> {
                if (!key.equals(activeTab)) {
                    activeTab = key;
                    refresh();
                }
            });
            bottomNavBox.addView(tabBtn);
        }
    }

    private void renderBanner() {
        bannerBox.removeAllViews();
        boolean open = db.isSessionOpenNow(session);
        String override = db.orderingOverride();
        String msg;
        int color;
        if (open && override.startsWith("open:")) {
            msg = "🟢 " + session + " ordering is OPEN (opened by manager)";
            color = Ui.GREEN;
        } else if (open) {
            msg = "🟢 " + session + " ordering is OPEN • " + DBHelper.sessionTimingText(session);
            color = Ui.GREEN;
        } else if ("closed".equals(override)) {
            msg = "🔴 Ordering is closed by the manager right now";
            color = Color.parseColor("#E11D48");
        } else {
            msg = "🔴 " + session + " is closed (" + DBHelper.sessionTimingText(session) +
                    ") • " + db.nextSessionText();
            color = Color.parseColor("#E11D48");
        }
        TextView banner = Ui.text(this, msg, 12, color, true);
        banner.setGravity(Gravity.CENTER);
        banner.setBackground(Ui.rounded(Color.argb(24, Color.red(color),
                Color.green(color), Color.blue(color)), 12, this));
        banner.setPadding(Ui.dp(this, 14), Ui.dp(this, 9), Ui.dp(this, 14), Ui.dp(this, 9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 2));
        banner.setLayoutParams(lp);
        bannerBox.addView(banner);
    }

    private void renderChips() {
        chipsBox.removeAllViews();
        String[] icons = {"🌅 Breakfast", "🍛 Lunch", "🍩 Snacks"};
        for (int i = 0; i < DBHelper.SESSIONS.length; i++) {
            final String s = DBHelper.SESSIONS[i];
            boolean selected = s.equals(session);
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setBackground(selected
                    ? Ui.roundedStroke(Color.parseColor("#F0FDFA"), Ui.PRIMARY, 16, this)
                    : Ui.roundedStroke(Ui.WHITE, Color.parseColor("#E2E8F0"), 16, this));
            tile.setElevation(selected ? Ui.dp(this, 3) : 0);
            tile.setPadding(Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i < DBHelper.SESSIONS.length - 1) lp.setMargins(0, 0, Ui.dp(this, 8), 0);
            tile.setLayoutParams(lp);

            TextView title = Ui.text(this, icons[i], 12, selected ? Ui.PRIMARY : Ui.DARK, true);
            title.setSingleLine(true);
            title.setGravity(Gravity.CENTER);
            tile.addView(title);

            TextView sub = Ui.text(this, DBHelper.sessionTimingText(s), 10,
                    selected ? Ui.PRIMARY : Ui.GREY, false);
            sub.setSingleLine(true);
            sub.setGravity(Gravity.CENTER);
            tile.addView(sub);

            tile.setOnClickListener(v -> {
                if (!s.equals(session)) {
                    session = s;
                    cart.clear();
                    refresh();
                }
            });
            chipsBox.addView(tile);
        }
    }

    private void renderFilters() {
        filterBox.removeAllViews();
        String[] filters = {"All", "🟢 Veg", "🔴 Non-veg"};
        String[] keys = {"All", "Veg", "Non-veg"};
        for (int i = 0; i < filters.length; i++) {
            final String key = keys[i];
            boolean selected = key.equals(vegFilter);
            TextView chip = Ui.text(this, filters[i], 13,
                    selected ? Ui.WHITE : Ui.DARK, true);
            chip.setSingleLine(true);
            chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            chip.setBackground(selected ? Ui.rounded(Ui.GREEN, 24, this)
                    : Ui.roundedStroke(Ui.WHITE, Color.parseColor("#E0E0E6"), 24, this));
            chip.setPadding(Ui.dp(this, 14), Ui.dp(this, 7), Ui.dp(this, 14), Ui.dp(this, 7));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 10), 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> { vegFilter = key; renderFilters(); renderMenu(); });
            filterBox.addView(chip);
        }
        TextView hint = Ui.text(this, "♥ = favourite, shown first", 11, Ui.GREY, false);
        hint.setSingleLine(true);
        filterBox.addView(hint);
    }

    private void renderMenu() {
        menuBox.removeAllViews();
        // Favourites for this student come first (sorted in DB query)
        List<DBHelper.MenuItem> items = db.getMenu(session);
        boolean any = false;
        for (DBHelper.MenuItem item : items) {
            if ("Veg".equals(vegFilter) && !item.isVeg) continue;
            if ("Non-veg".equals(vegFilter) && item.isVeg) continue;
            if (!search.isEmpty() && !item.name.toLowerCase().contains(search)) continue;
            any = true;
            menuBox.addView(menuCard(item));
        }
        if (!any) {
            TextView empty = Ui.text(this, "No " + ("All".equals(vegFilter) ? "" : vegFilter.toLowerCase() + " ") + "items found for " + session + " 😕\nTry another session or filter above.", 15, Ui.GREY, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, Ui.dp(this, 30), 0, Ui.dp(this, 30));
            menuBox.addView(empty);
        }
    }

    private View menuCard(DBHelper.MenuItem item) {
        LinearLayout card = Ui.card(this);
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.TOP);

        // ---- Left: Veg badge, Name, Price, Stock pill ----
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        ilp.setMargins(0, 0, Ui.dp(this, 14), 0);
        info.setLayoutParams(ilp);

        TextView vegTag = Ui.text(this, item.isVeg ? "🟢 VEG" : "🔴 NON-VEG", 11,
                item.isVeg ? Ui.GREEN : Color.parseColor("#DC2626"), true);
        info.addView(vegTag);
        info.addView(Ui.spacer(this, 3));

        TextView nameView = Ui.text(this, item.name, 17, Ui.DARK, true);
        info.addView(nameView);
        info.addView(Ui.spacer(this, 4));

        TextView priceView = Ui.text(this, Ui.rupees(item.price), 16, Ui.DARK, true);
        info.addView(priceView);
        info.addView(Ui.spacer(this, 8));

        if (item.stock <= 0) {
            info.addView(Ui.pill(this, "SOLD OUT", Color.parseColor("#FEE2E2"), Color.parseColor("#DC2626")));
        } else if (item.stock <= 5) {
            info.addView(Ui.pill(this, "🔥 Only " + item.stock + " left!", Color.parseColor("#FEE2E2"), Color.parseColor("#DC2626")));
        } else if (item.stock <= 10) {
            info.addView(Ui.pill(this, "Only " + item.stock + " left!", Color.parseColor("#FEF3C7"), Color.parseColor("#D97706")));
        } else {
            info.addView(Ui.pill(this, item.stock + " portions left", Color.parseColor("#DCFCE7"), Ui.GREEN));
        }
        info.addView(Ui.spacer(this, 6));
        info.addView(Ui.text(this, "Pay online (test)", 11, Ui.GREY, false));
        row.addView(info);

        // ---- Right: Food photo + favourite badge + overlapping ADD / stepper ----
        FrameLayout mediaBox = new FrameLayout(this);
        mediaBox.setLayoutParams(new LinearLayout.LayoutParams(
                Ui.dp(this, 114), Ui.dp(this, 124)));

        FrameLayout photo = Ui.foodImage(this, item, 114, 106);
        FrameLayout.LayoutParams photoLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 114), Ui.dp(this, 106));
        photoLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        mediaBox.addView(photo, photoLp);

        TextView heart = Ui.text(this, item.isFavourite ? "♥" : "♡", 16,
                item.isFavourite ? Ui.PRIMARY : Ui.GREY, true);
        heart.setGravity(Gravity.CENTER);
        heart.setBackground(Ui.rounded(Color.parseColor("#E6FFFFFF"), 16, this));
        heart.setElevation(Ui.dp(this, 2));
        heart.setPadding(Ui.dp(this, 7), Ui.dp(this, 3), Ui.dp(this, 7), Ui.dp(this, 3));
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.gravity = Gravity.TOP | Gravity.END;
        hlp.setMargins(0, Ui.dp(this, 6), Ui.dp(this, 6), 0);
        heart.setOnClickListener(v -> {
            boolean nowFav = !item.isFavourite;
            db.toggleFavourite(item.id, error -> {
                if (error != null) toast("Could not save favourite: " + error);
                renderMenu();
            });
            toast(nowFav ? item.name + " added to favourites ♥"
                    : item.name + " removed from favourites");
            renderMenu();
        });
        mediaBox.addView(heart, hlp);

        int qty = cart.containsKey(item.id) ? cart.get(item.id) : 0;
        FrameLayout.LayoutParams btnLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;

        if (!db.isSessionOpenNow(session)) {
            TextView closed = Ui.pill(this, "Closed", Color.parseColor("#F1F5F9"), Ui.GREY);
            closed.setElevation(Ui.dp(this, 3));
            mediaBox.addView(closed, btnLp);
        } else if (item.stock > 0) {
            if (qty == 0) {
                TextView add = Ui.text(this, "ADD +", 14, Ui.GREEN, true);
                add.setGravity(Gravity.CENTER);
                add.setBackground(Ui.roundedStroke(Ui.WHITE, Color.parseColor("#BBF7D0"), 12, this));
                add.setElevation(Ui.dp(this, 4));
                add.setPadding(Ui.dp(this, 20), Ui.dp(this, 7), Ui.dp(this, 20), Ui.dp(this, 7));
                add.setOnClickListener(v -> changeQty(item, 1));
                mediaBox.addView(add, btnLp);
            } else {
                LinearLayout stepper = Ui.row(this);
                stepper.setBackground(Ui.rounded(Ui.GREEN, 12, this));
                stepper.setElevation(Ui.dp(this, 4));
                stepper.addView(stepBtn("−", v -> changeQty(item, -1)));
                TextView q = Ui.text(this, String.valueOf(qty), 15, Ui.WHITE, true);
                q.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
                stepper.addView(q);
                stepper.addView(stepBtn("+", v -> changeQty(item, 1)));
                mediaBox.addView(stepper, btnLp);
            }
        }
        row.addView(mediaBox);
        card.addView(row);
        return card;
    }

    private TextView stepBtn(String label, View.OnClickListener click) {
        TextView b = Ui.text(this, label, 18, Ui.WHITE, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.dp(this, 12), Ui.dp(this, 7), Ui.dp(this, 12), Ui.dp(this, 7));
        b.setOnClickListener(click);
        return b;
    }

    private void changeQty(DBHelper.MenuItem item, int delta) {
        int qty = (cart.containsKey(item.id) ? cart.get(item.id) : 0) + delta;
        if (qty > MAX_QTY_PER_ITEM) {
            toast("Max " + MAX_QTY_PER_ITEM + " portions per item (fake-booking rule)");
            return;
        }
        if (qty > item.stock) {
            toast("Only " + item.stock + " left");
            return;
        }
        if (qty <= 0) cart.remove(item.id);
        else cart.put(item.id, qty);
        renderMenu();
        renderCartBar();
    }

    private double cartTotal() {
        double total = 0;
        for (DBHelper.MenuItem item : db.getMenu(session)) {
            Integer q = cart.get(item.id);
            if (q != null) total += item.price * q;
        }
        return total;
    }

    private int cartCount() {
        int n = 0;
        for (int q : cart.values()) n += q;
        return n;
    }

    private void renderCartBar() {
        if (cart.isEmpty()) {
            cartBar.setVisibility(View.GONE);
            return;
        }
        cartBar.setVisibility(View.VISIBLE);
        cartText.setText(cartCount() + " item(s)  •  " + Ui.rupees(cartTotal()) + "\nPay first (test mode)");
        if (!placingOrder) cartButton.setText("Pay " + Ui.rupees(cartTotal()) + " →");
        cartButton.setSingleLine(true);
        cartButton.setEllipsize(android.text.TextUtils.TruncateAt.END);
        cartText.setTextSize(14);
    }

    private void confirmOrder() {
        StringBuilder sb = new StringBuilder();
        for (DBHelper.MenuItem item : db.getMenu(session)) {
            Integer q = cart.get(item.id);
            if (q != null) sb.append(item.name).append(" x").append(q)
                    .append("  —  ").append(Ui.rupees(item.price * q)).append("\n");
        }
        sb.append("\nTotal: ").append(Ui.rupees(cartTotal()))
          .append("\nPay first through the test checkout (no real money).")
          .append("\n\nNote: if you don't collect, you get a no-show strike.");

        dialogOpen = true;
        new AlertDialog.Builder(this)
                .setTitle("Confirm " + session + " order")
                .setMessage(sb.toString())
                .setPositiveButton("Pay " + Ui.rupees(cartTotal()), (d, w) -> { dialogOpen = false; showCheckout(); })
                .setNegativeButton("Cancel", (d, w) -> dialogOpen = false)
                .setOnCancelListener(d -> dialogOpen = false)
                .show();
    }

    /** Called ONLY after the mock test payment succeeds (pay-first).
     *  If order creation then fails, the student is told a test refund
     *  was initiated instead of being left paid-without-order. */
    private void placeOrderAfterPayment(String method, String paymentId, double amount) {
        if (placingOrder) return;
        placingOrder = true;
        cartButton.setText("Placing…");
        db.placeOrder(session, new HashMap<>(cart), method, paymentId, (error, code) -> {
            placingOrder = false;
            if (isFinishing() || isDestroyed()) return;
            renderCartBar();
            dialogOpen = true;
            if (error != null) {
                new AlertDialog.Builder(this)
                        .setTitle("Order could not be placed")
                        .setMessage(error + "\n\n↩️ Refund initiated (test) "
                                + Ui.rupees(amount) + " to your " + method
                                + " (" + paymentId + "). No real money was charged.")
                        .setPositiveButton("OK", (d, w) -> dialogOpen = false)
                        .setOnCancelListener(d -> dialogOpen = false)
                        .show();
                loadFromCloud(false);
                return;
            }
            cart.clear();
            activeTab = "Orders";
            refresh();
            new AlertDialog.Builder(this)
                    .setTitle("Order placed 🎉")
                    .setMessage("Paid ✓ (Test) " + Ui.rupees(amount) + " via " + method
                            + "\nTransaction: " + paymentId
                            + "\n\nYour pickup code is " + code
                            + "\nShow this code at the counter when the status becomes Ready. "
                            + "Nothing to pay at the counter.")
                    .setPositiveButton("OK", (d, w) -> dialogOpen = false)
                    .setOnCancelListener(d -> dialogOpen = false)
                    .show();
            loadFromCloud(false);
        });
    }

    // ---------------- Test-mode payment checkout (v5.1) ----------------
    // Mock gateway: NO real money, no UPI deep link, no gateway SDK.
    // Test credentials: UPI success@oktest / failure@oktest,
    // card 4111 1111 1111 1111 (success), card ending 0002 (declined).

    private void showCheckout() {
        if (cart.isEmpty()) { toast("Cart is empty"); return; }
        dialogOpen = true;
        processingPayment = false;
        ScrollView scroll = new ScrollView(this);
        checkoutBox = new LinearLayout(this);
        checkoutBox.setOrientation(LinearLayout.VERTICAL);
        checkoutBox.setPadding(Ui.dp(this, 22), Ui.dp(this, 14), Ui.dp(this, 22), Ui.dp(this, 14));
        scroll.addView(checkoutBox);
        checkoutDialog = new AlertDialog.Builder(this)
                .setTitle("💳 Checkout")
                .setView(scroll)
                .setOnCancelListener(d -> { if (!processingPayment) dialogOpen = false; })
                .create();
        checkoutDialog.setCanceledOnTouchOutside(false);
        renderCheckoutForm();
        checkoutDialog.show();
    }

    private TextView checkoutBtn(String label, int bg, int fg) {
        TextView b = Ui.text(this, label, 15, fg, true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setBackground(Ui.rounded(bg, 12, this));
        b.setPadding(Ui.dp(this, 10), Ui.dp(this, 13), Ui.dp(this, 10), Ui.dp(this, 13));
        return b;
    }

    private EditText checkoutInput(String hint, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setTextSize(15);
        e.setInputType(inputType);
        e.setBackground(Ui.roundedStroke(Ui.LIGHT, Color.parseColor("#E0E0E6"), 12, this));
        e.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        return e;
    }

    private void renderCheckoutForm() {
        checkoutBox.setGravity(Gravity.NO_GRAVITY);
        checkoutBox.removeAllViews();
        double amount = cartTotal();

        TextView banner = Ui.text(this, "🧪 TEST MODE — no real money will be charged", 13, Ui.ORANGE, true);
        banner.setGravity(Gravity.CENTER);
        banner.setBackground(Ui.rounded(Color.parseColor("#FFF1E0"), 10, this));
        banner.setPadding(Ui.dp(this, 10), Ui.dp(this, 9), Ui.dp(this, 10), Ui.dp(this, 9));
        checkoutBox.addView(banner);
        checkoutBox.addView(Ui.spacer(this, 12));

        TextView amt = Ui.text(this, Ui.rupees(amount), 30, Ui.DARK, true);
        amt.setGravity(Gravity.CENTER);
        checkoutBox.addView(amt);
        TextView sub = Ui.text(this, "MES Canteen • " + session + " order • " + cartCount() + " item(s)", 13, Ui.GREY, false);
        sub.setGravity(Gravity.CENTER);
        checkoutBox.addView(sub);
        checkoutBox.addView(Ui.spacer(this, 16));

        // Method tabs
        String[] methods = {"UPI", "Card", "Netbanking"};
        LinearLayout tabs = Ui.row(this);
        for (String m : methods) {
            boolean sel = m.equals(payMethod);
            TextView tab = Ui.text(this, m, 14, sel ? Ui.WHITE : Ui.DARK, true);
            tab.setGravity(Gravity.CENTER);
            tab.setSingleLine(true);
            tab.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tab.setBackground(sel ? Ui.rounded(Ui.PRIMARY, 12, this)
                    : Ui.roundedStroke(Ui.WHITE, Color.parseColor("#E0E0E6"), 12, this));
            tab.setPadding(Ui.dp(this, 6), Ui.dp(this, 11), Ui.dp(this, 6), Ui.dp(this, 11));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            lp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
            tab.setLayoutParams(lp);
            tab.setOnClickListener(v -> { payMethod = m; renderCheckoutForm(); });
            tabs.addView(tab);
        }
        checkoutBox.addView(tabs);
        checkoutBox.addView(Ui.spacer(this, 16));

        TextView errorView = Ui.text(this, "", 13, Ui.PRIMARY, true);
        errorView.setVisibility(View.GONE);

        EditText etUpi = null, etCardNo = null, etExpiry = null, etCvv = null, etName = null;

        if ("UPI".equals(payMethod)) {
            checkoutBox.addView(Ui.text(this, "UPI ID", 14, Ui.DARK, true));
            checkoutBox.addView(Ui.spacer(this, 6));
            etUpi = checkoutInput("success@oktest",
                    android.text.InputType.TYPE_CLASS_TEXT
                            | android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
            etUpi.setText(savedUpi);
            checkoutBox.addView(etUpi);
            checkoutBox.addView(Ui.spacer(this, 6));
            checkoutBox.addView(Ui.text(this, "Test IDs: success@oktest (paid) • failure@oktest (failed)", 12, Ui.GREY, false));
        } else if ("Card".equals(payMethod)) {
            checkoutBox.addView(Ui.text(this, "Card number", 14, Ui.DARK, true));
            checkoutBox.addView(Ui.spacer(this, 6));
            etCardNo = checkoutInput("4111 1111 1111 1111", android.text.InputType.TYPE_CLASS_NUMBER);
            etCardNo.setText(savedCardNo);
            addCardFormatter(etCardNo);
            checkoutBox.addView(etCardNo);
            checkoutBox.addView(Ui.spacer(this, 10));
            LinearLayout row = Ui.row(this);
            etExpiry = checkoutInput("MM/YY", android.text.InputType.TYPE_CLASS_NUMBER);
            etExpiry.setText(savedCardExpiry);
            addExpiryFormatter(etExpiry);
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            elp.setMargins(0, 0, Ui.dp(this, 10), 0);
            etExpiry.setLayoutParams(elp);
            row.addView(etExpiry);
            etCvv = checkoutInput("CVV", android.text.InputType.TYPE_CLASS_NUMBER
                    | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
            etCvv.setText(savedCardCvv);
            etCvv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            row.addView(etCvv);
            checkoutBox.addView(row);
            checkoutBox.addView(Ui.spacer(this, 10));
            etName = checkoutInput("Name on card", android.text.InputType.TYPE_CLASS_TEXT
                    | android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS);
            etName.setText(savedCardName);
            checkoutBox.addView(etName);
            checkoutBox.addView(Ui.spacer(this, 6));
            checkoutBox.addView(Ui.text(this, "Test card: 4111 1111 1111 1111, any future expiry/CVV. Card ending 0002 is declined.", 12, Ui.GREY, false));
        } else {
            checkoutBox.addView(Ui.text(this, "Select your bank", 14, Ui.DARK, true));
            checkoutBox.addView(Ui.spacer(this, 8));
            String[] banks = {"SBI", "HDFC Bank", "ICICI Bank", "Axis Bank", "Federal Bank"};
            for (String bank : banks) {
                boolean sel = bank.equals(selectedBank);
                TextView rowView = Ui.text(this, (sel ? "◉  " : "○  ") + bank, 15,
                        sel ? Ui.PRIMARY : Ui.DARK, sel);
                rowView.setSingleLine(true);
                rowView.setEllipsize(android.text.TextUtils.TruncateAt.END);
                rowView.setBackground(sel ? Ui.rounded(Color.parseColor("#FDE8E8"), 12, this)
                        : Ui.roundedStroke(Ui.WHITE, Color.parseColor("#E0E0E6"), 12, this));
                rowView.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMargins(0, 0, 0, Ui.dp(this, 8));
                rowView.setLayoutParams(lp);
                rowView.setOnClickListener(v -> { selectedBank = bank; renderCheckoutForm(); });
                checkoutBox.addView(rowView);
            }
        }

        checkoutBox.addView(Ui.spacer(this, 8));
        checkoutBox.addView(errorView);
        checkoutBox.addView(Ui.spacer(this, 8));

        final EditText fUpi = etUpi, fCardNo = etCardNo, fExpiry = etExpiry, fCvv = etCvv, fName = etName;
        TextView payBtn = checkoutBtn("Pay " + Ui.rupees(amount) + " (Test)", Ui.GREEN, Ui.WHITE);
        payBtn.setOnClickListener(v -> {
            String error = validateAndSave(fUpi, fCardNo, fExpiry, fCvv, fName);
            if (error != null) {
                errorView.setText("⚠️ " + error);
                errorView.setVisibility(View.VISIBLE);
                return;
            }
            processTestPayment(amount);
        });
        checkoutBox.addView(payBtn);
        checkoutBox.addView(Ui.spacer(this, 10));
        TextView cancelBtn = checkoutBtn("Cancel payment", Color.parseColor("#EEEEF2"), Ui.GREY);
        cancelBtn.setOnClickListener(v -> {
            dialogOpen = false;
            checkoutDialog.dismiss();
            toast("Payment cancelled — cart kept, no order placed");
        });
        checkoutBox.addView(cancelBtn);
    }

    /** Validate the chosen method; returns error text or null if OK.
     *  Also saves typed values so switching tabs / retry keeps them. */
    private String validateAndSave(EditText etUpi, EditText etCardNo,
                                   EditText etExpiry, EditText etCvv, EditText etName) {
        if ("UPI".equals(payMethod)) {
            savedUpi = etUpi.getText().toString().trim();
            if (!savedUpi.contains("@") || savedUpi.startsWith("@") || savedUpi.endsWith("@"))
                return "Enter a valid UPI ID, e.g. success@oktest";
            return null;
        }
        if ("Card".equals(payMethod)) {
            savedCardNo = etCardNo.getText().toString().trim();
            savedCardExpiry = etExpiry.getText().toString().trim();
            savedCardCvv = etCvv.getText().toString().trim();
            savedCardName = etName.getText().toString().trim();
            String digits = savedCardNo.replaceAll("[^0-9]", "");
            if (digits.length() != 16) return "Enter the 16-digit test card number";
            String[] parts = savedCardExpiry.split("/");
            if (parts.length != 2) return "Enter expiry as MM/YY";
            try {
                int mm = Integer.parseInt(parts[0]);
                int yy = 2000 + Integer.parseInt(parts[1]);
                if (mm < 1 || mm > 12) return "Expiry month must be 01-12";
                Calendar cal = Calendar.getInstance();
                int curY = cal.get(Calendar.YEAR), curM = cal.get(Calendar.MONTH) + 1;
                if (yy < curY || (yy == curY && mm < curM)) return "Card is expired";
            } catch (NumberFormatException e) {
                return "Enter expiry as MM/YY";
            }
            if (savedCardCvv.length() != 3) return "Enter the 3-digit CVV";
            if (savedCardName.isEmpty()) return "Enter the name on card";
            return null;
        }
        return null; // Netbanking: a bank is always selected
    }

    private boolean testPaymentShouldSucceed() {
        if ("UPI".equals(payMethod))
            return !"failure@oktest".equalsIgnoreCase(savedUpi);
        if ("Card".equals(payMethod)) {
            String digits = savedCardNo.replaceAll("[^0-9]", "");
            return !digits.endsWith("0002");
        }
        return true; // Netbanking test always succeeds
    }

    private String newPaymentId() {
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        java.util.Random r = new java.util.Random();
        StringBuilder sb = new StringBuilder("pay_test_");
        for (int i = 0; i < 10; i++) sb.append(chars.charAt(r.nextInt(chars.length())));
        return sb.toString();
    }

    private void processTestPayment(double amount) {
        processingPayment = true;
        checkoutDialog.setCancelable(false); // back press blocked while processing
        checkoutBox.removeAllViews();
        checkoutBox.setGravity(Gravity.CENTER);
        ProgressBar spinner = new ProgressBar(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.gravity = Gravity.CENTER_HORIZONTAL;
        spinner.setLayoutParams(slp);
        checkoutBox.addView(spinner);
        checkoutBox.addView(Ui.spacer(this, 16));
        TextView msg = Ui.text(this, "Processing payment…", 17, Ui.DARK, true);
        msg.setGravity(Gravity.CENTER);
        checkoutBox.addView(msg);
        TextView sub = Ui.text(this, "Contacting test bank • Do not press back", 13, Ui.GREY, false);
        sub.setGravity(Gravity.CENTER);
        checkoutBox.addView(sub);
        checkoutBox.addView(Ui.spacer(this, 20));

        boolean success = testPaymentShouldSucceed();
        String method = "Netbanking".equals(payMethod)
                ? "Netbanking (" + selectedBank + ")" : payMethod;
        poller.postDelayed(() -> {
            processingPayment = false;
            if (isFinishing() || isDestroyed() || checkoutDialog == null || !checkoutDialog.isShowing()) return;
            if (success) showPaymentSuccess(amount, method, newPaymentId());
            else showPaymentFailure(amount, method);
        }, 1800);
    }

    private void showPaymentSuccess(double amount, String method, String paymentId) {
        checkoutDialog.setCancelable(false); // paid: must continue to place order
        checkoutBox.removeAllViews();
        checkoutBox.setGravity(Gravity.CENTER);
        TextView check = Ui.text(this, "✅", 52, Ui.GREEN, true);
        check.setGravity(Gravity.CENTER);
        checkoutBox.addView(check);
        TextView title = Ui.text(this, "Payment successful", 20, Ui.GREEN, true);
        title.setGravity(Gravity.CENTER);
        checkoutBox.addView(title);
        checkoutBox.addView(Ui.spacer(this, 8));
        TextView detail = Ui.text(this, Ui.rupees(amount) + " via " + method
                + "\nTransaction: " + paymentId + "\n(Test mode — no real money charged)",
                14, Ui.GREY, false);
        detail.setGravity(Gravity.CENTER);
        checkoutBox.addView(detail);
        checkoutBox.addView(Ui.spacer(this, 18));
        TextView cont = checkoutBtn("Continue →", Ui.GREEN, Ui.WHITE);
        cont.setOnClickListener(v -> {
            dialogOpen = false;
            checkoutDialog.dismiss();
            // Order is created ONLY now, after payment success.
            placeOrderAfterPayment(method, paymentId, amount);
        });
        checkoutBox.addView(cont);
    }

    private void showPaymentFailure(double amount, String method) {
        checkoutDialog.setCancelable(true);
        checkoutBox.removeAllViews();
        checkoutBox.setGravity(Gravity.CENTER);
        TextView cross = Ui.text(this, "❌", 52, Ui.PRIMARY, true);
        cross.setGravity(Gravity.CENTER);
        checkoutBox.addView(cross);
        TextView title = Ui.text(this, "Payment failed", 20, Ui.PRIMARY, true);
        title.setGravity(Gravity.CENTER);
        checkoutBox.addView(title);
        checkoutBox.addView(Ui.spacer(this, 8));
        String reason = "UPI".equals(payMethod)
                ? "The test UPI ID declined the payment."
                : "The test card was declined by the bank.";
        TextView detail = Ui.text(this, reason + "\n" + Ui.rupees(amount) + " via " + method
                + " was not charged. Your cart is safe, no order was placed.",
                14, Ui.GREY, false);
        detail.setGravity(Gravity.CENTER);
        checkoutBox.addView(detail);
        checkoutBox.addView(Ui.spacer(this, 18));
        TextView retry = checkoutBtn("Try again", Ui.PRIMARY, Ui.WHITE);
        retry.setOnClickListener(v -> {
            checkoutBox.setGravity(Gravity.NO_GRAVITY);
            renderCheckoutForm();
        });
        checkoutBox.addView(retry);
        checkoutBox.addView(Ui.spacer(this, 10));
        TextView cancel = checkoutBtn("Cancel", Color.parseColor("#EEEEF2"), Ui.GREY);
        cancel.setOnClickListener(v -> {
            dialogOpen = false;
            checkoutDialog.dismiss();
        });
        checkoutBox.addView(cancel);
    }

    private void addCardFormatter(EditText e) {
        e.addTextChangedListener(new TextWatcher() {
            private boolean formatting = false;
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) {
                if (formatting) return;
                String digits = s.toString().replaceAll("[^0-9]", "");
                if (digits.length() > 16) digits = digits.substring(0, 16);
                StringBuilder out = new StringBuilder();
                for (int i = 0; i < digits.length(); i++) {
                    if (i > 0 && i % 4 == 0) out.append(' ');
                    out.append(digits.charAt(i));
                }
                formatting = true;
                e.setText(out.toString());
                e.setSelection(out.length());
                formatting = false;
            }
        });
    }

    private void addExpiryFormatter(EditText e) {
        e.addTextChangedListener(new TextWatcher() {
            private boolean formatting = false;
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) {
                if (formatting) return;
                String digits = s.toString().replaceAll("[^0-9]", "");
                if (digits.length() > 4) digits = digits.substring(0, 4);
                String out = digits.length() > 2
                        ? digits.substring(0, 2) + "/" + digits.substring(2) : digits;
                formatting = true;
                e.setText(out);
                e.setSelection(out.length());
                formatting = false;
            }
        });
    }

    private void renderOrders() {
        ordersBox.removeAllViews();
        List<DBHelper.Order> orders = db.getOrdersForUser(userId);
        if (orders.isEmpty()) {
            TextView empty = Ui.text(this, "No orders yet. Your orders will appear here.", 14, Ui.GREY, false);
            empty.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), Ui.dp(this, 8));
            ordersBox.addView(empty);
            return;
        }
        for (DBHelper.Order o : orders) {
            LinearLayout card = Ui.card(this);
            LinearLayout top = Ui.row(this);
            TextView code = Ui.text(this, "Pickup code  " + o.code, 16, Ui.DARK, true);
            code.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            top.addView(code);
            int sc = Ui.statusColor(o.status);
            top.addView(Ui.pill(this, o.status, Color.argb(30, Color.red(sc), Color.green(sc), Color.blue(sc)), sc));
            card.addView(top);
            card.addView(Ui.spacer(this, 4));
            card.addView(Ui.text(this, o.itemsText, 14, Ui.GREY, false));
            card.addView(Ui.text(this, o.session + " • " + o.createdAt + " • " + Ui.rupees(o.total), 13, Ui.GREY, false));
            if (o.paymentStatus != null && !o.paymentStatus.isEmpty()) {
                String payLine;
                int payColor;
                if ("Refunded (Test)".equals(o.paymentStatus)) {
                    payLine = "↩️ Refund initiated (test) " + Ui.rupees(o.total)
                            + (o.paymentId.isEmpty() ? "" : " • " + o.paymentId);
                    payColor = Ui.ORANGE;
                } else if (DBHelper.STATUS_NOSHOW.equals(o.status)) {
                    payLine = "Paid ✓ (Test) via " + o.paymentMethod
                            + " • No refund (no-show)";
                    payColor = Ui.PRIMARY;
                } else {
                    payLine = "Paid ✓ (Test) via " + o.paymentMethod
                            + (o.paymentId.isEmpty() ? "" : " • " + o.paymentId);
                    payColor = Ui.GREEN;
                }
                TextView pay = Ui.text(this, payLine, 12, payColor, true);
                pay.setSingleLine(true);
                pay.setEllipsize(android.text.TextUtils.TruncateAt.END);
                card.addView(pay);
            }
            card.addView(Ui.spacer(this, 10));
            card.addView(timeline(o.status));
            if (DBHelper.STATUS_PENDING.equals(o.status)) {
                int ahead = db.queueAhead(o);
                TextView queue = Ui.text(this, ahead == 0
                        ? "👥 You're next in the queue 🎉"
                        : "👥 " + ahead + " order(s) ahead of yours", 13, Ui.ORANGE, true);
                queue.setPadding(0, Ui.dp(this, 8), 0, 0);
                card.addView(queue);
            }
            if (DBHelper.STATUS_COLLECTED.equals(o.status)
                    || DBHelper.STATUS_CANCELLED.equals(o.status)) {
                card.addView(Ui.spacer(this, 8));
                TextView reorder = Ui.text(this, "↻  Order again", 14, Ui.GREEN, true);
                reorder.setGravity(Gravity.CENTER);
                reorder.setSingleLine(true);
                reorder.setBackground(Ui.roundedStroke(
                        Color.parseColor("#E6F4EA"), Ui.GREEN, 10, this));
                reorder.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
                reorder.setOnClickListener(v -> reorder(o));
                card.addView(reorder);
            }
            if (DBHelper.STATUS_PENDING.equals(o.status)) {
                card.addView(Ui.spacer(this, 8));
                TextView cancel = Ui.text(this, "Cancel order", 14, Ui.PRIMARY, true);
                cancel.setGravity(Gravity.CENTER);
                cancel.setBackground(Ui.roundedStroke(Color.parseColor("#FDE8E8"), Ui.PRIMARY, 10, this));
                cancel.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
                cancel.setOnClickListener(v -> {
                    dialogOpen = true;
                    new AlertDialog.Builder(this)
                            .setTitle("Cancel this order?")
                            .setMessage("The quantity will return to stock and " + Ui.rupees(o.total) + " will be refunded (test mode).")
                            .setPositiveButton("Yes, cancel", (d, w) -> {
                                dialogOpen = false;
                                db.cancelOrder(o, error -> {
                                    toast(error == null ? "Order cancelled • Refund initiated (test) " + Ui.rupees(o.total)
                                            : "Could not cancel: " + error);
                                    loadFromCloud(false);
                                });
                            })
                            .setNegativeButton("No", (d, w) -> dialogOpen = false)
                            .setOnCancelListener(d -> dialogOpen = false)
                            .show();
                });
                card.addView(cancel);
            }
            ordersBox.addView(card);
        }
    }

    /** Visual order progress: Pending -> Ready -> Collected.
     *  Mirrors the manager's Mark Ready / Collected & Paid taps, so the
     *  student sees the same state the manager set. Cancelled and
     *  No-show get their own distinct banner instead. */
    private View timeline(String status) {
        if (DBHelper.STATUS_CANCELLED.equals(status)
                || DBHelper.STATUS_NOSHOW.equals(status)) {
            boolean noShow = DBHelper.STATUS_NOSHOW.equals(status);
            TextView banner = Ui.text(this, noShow
                    ? "🚫 No-show — order was ready but not collected (strike added)"
                    : "❌ Cancelled — quantity returned to stock",
                    13, Ui.PRIMARY, true);
            banner.setGravity(Gravity.CENTER);
            banner.setBackground(Ui.rounded(Color.parseColor("#FDE8E8"), 10, this));
            banner.setPadding(Ui.dp(this, 10), Ui.dp(this, 9), Ui.dp(this, 10), Ui.dp(this, 9));
            return banner;
        }
        int step = DBHelper.STATUS_COLLECTED.equals(status) ? 2
                : DBHelper.STATUS_READY.equals(status) ? 1 : 0;
        String[] labels = {"Pending", "Ready", "Collected"};
        LinearLayout row = Ui.row(this);
        for (int i = 0; i < 3; i++) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER);
            boolean done = i <= step;
            TextView dot = Ui.text(this, done ? "●" : "○", 20,
                    done ? Ui.GREEN : Color.parseColor("#C9C9D1"), true);
            dot.setGravity(Gravity.CENTER);
            col.addView(dot);
            TextView label = Ui.text(this, labels[i], 11,
                    done ? Ui.GREEN : Ui.GREY, done);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            col.addView(label);
            row.addView(col);
            if (i < 2) {
                View line = new View(this);
                line.setBackgroundColor(i < step ? Ui.GREEN
                        : Color.parseColor("#E0E0E6"));
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                        0, Ui.dp(this, 3), 1);
                llp.setMargins(Ui.dp(this, 6), 0, Ui.dp(this, 6), Ui.dp(this, 16));
                line.setLayoutParams(llp);
                row.addView(line);
            }
        }
        return row;
    }

    /** Add a past order's items back to the cart, respecting the same
     *  rules as normal ordering: session open, stock, max MAX_QTY_PER_ITEM per item,
     *  and one active order at a time. */
    private void reorder(DBHelper.Order o) {
        if (db.hasActiveOrder(userId)) {
            toast("You already have an active order. Collect or cancel it before ordering again.");
            return;
        }
        if (!db.isSessionOpenNow(o.session)) {
            toast(o.session + " ordering is closed (" +
                    DBHelper.sessionTimingText(o.session) + "). " + db.nextSessionText() + ".");
            return;
        }
        // Cart belongs to one session only; switching session clears it,
        // same as tapping a different session chip.
        if (!o.session.equals(session) && !cart.isEmpty()) cart.clear();
        StringBuilder added = new StringBuilder();
        StringBuilder skipped = new StringBuilder();
        for (DBHelper.OrderItem oi : o.items) {
            DBHelper.MenuItem item = db.getMenuItem(oi.itemId);
            if (item == null || !o.session.equals(item.session)) {
                skipped.append(oi.name).append(" (no longer on menu), ");
                continue;
            }
            int existing = cart.containsKey(item.id) ? cart.get(item.id) : 0;
            int canAdd = Math.min(oi.qty, Math.min(MAX_QTY_PER_ITEM - existing, item.stock - existing));
            if (canAdd <= 0) {
                skipped.append(item.name).append(item.stock <= 0
                        ? " (sold out), " : " (max " + MAX_QTY_PER_ITEM + " / low stock), ");
                continue;
            }
            cart.put(item.id, existing + canAdd);
            added.append(item.name).append(" x").append(existing + canAdd).append(", ");
            if (canAdd < oi.qty) {
                skipped.append(item.name).append(" (only ").append(canAdd)
                        .append(" added), ");
            }
        }
        session = o.session;
        refresh();
        if (added.length() == 0) {
            toast("Nothing could be added: " + trimList(skipped));
        } else {
            toast("Added to cart: " + trimList(added) +
                    (skipped.length() > 0 ? "\nSkipped: " + trimList(skipped) : "") +
                    "\nTap Pay when ready.");
        }
    }

    private String trimList(StringBuilder sb) {
        String t = sb.toString().trim();
        return t.endsWith(",") ? t.substring(0, t.length() - 1) : t;
    }

    /** Settings: profile, strike status, change password, rules, about. */
    private void showSettings() {
        DBHelper.User user = db.me;
        ScrollView scroll = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 22), Ui.dp(this, 10), Ui.dp(this, 22), Ui.dp(this, 10));
        scroll.addView(box);

        // Profile
        box.addView(Ui.text(this, "👤  " + (user == null ? userName : user.name), 18, Ui.DARK, true));
        box.addView(Ui.text(this, user == null ? (userEmail == null ? "" : userEmail) : user.email, 14, Ui.GREY, false));
        box.addView(Ui.spacer(this, 14));

        // Strike status
        int strikes = user == null ? 0 : user.strikes;
        String strikeText;
        int strikeColor;
        if (user != null && user.blockedUntil > System.currentTimeMillis()) {
            String until = new java.text.SimpleDateFormat("dd MMM, hh:mm a", java.util.Locale.US)
                    .format(new java.util.Date(user.blockedUntil));
            strikeText = "🚫 Ordering blocked until " + until + " (" + strikes + " strikes)";
            strikeColor = Ui.PRIMARY;
        } else if (strikes == 0) {
            strikeText = "✅ No strikes. Good record!";
            strikeColor = Ui.GREEN;
        } else {
            strikeText = "⚠️ " + strikes + " strike(s). 2nd strike blocks ordering 3 days, 3rd blocks 7 days.";
            strikeColor = Ui.ORANGE;
        }
        TextView strikeView = Ui.text(this, strikeText, 14, strikeColor, true);
        strikeView.setBackground(Ui.rounded(Color.argb(25, Color.red(strikeColor),
                Color.green(strikeColor), Color.blue(strikeColor)), 12, this));
        strikeView.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        box.addView(strikeView);
        box.addView(Ui.spacer(this, 18));

        // Change password
        box.addView(Ui.text(this, "Change password", 16, Ui.DARK, true));
        box.addView(Ui.spacer(this, 8));
        EditText etOld = settingsInput("Current password");
        EditText etNew = settingsInput("New password (min 6 characters)");
        box.addView(etOld);
        box.addView(Ui.spacer(this, 10));
        box.addView(etNew);
        box.addView(Ui.spacer(this, 10));
        Button btnChange = new Button(this);
        btnChange.setText("Update password");
        btnChange.setAllCaps(false);
        btnChange.setTextColor(Ui.WHITE);
        btnChange.setBackground(Ui.rounded(Ui.PRIMARY, 12, this));
        btnChange.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        box.addView(btnChange);
        box.addView(Ui.spacer(this, 18));

        // How it works / rules
        box.addView(Ui.text(this, "How ordering works", 16, Ui.DARK, true));
        box.addView(Ui.spacer(this, 6));
        TextView rules = Ui.text(this,
                "1. Order from the current session menu and pay first through the test checkout (TEST MODE - no real money).\n" +
                "2. After payment succeeds you get a pickup code, e.g. A-903.\n" +
                "3. When status is Ready, show the code at the counter. Nothing to pay there.\n" +
                "4. One active order at a time, max " + MAX_QTY_PER_ITEM + " of any item.\n" +
                "5. Cancel while Pending = full refund (test). After Ready, not collecting = no-show strike and no refund.",
                14, Ui.GREY, false);
        rules.setLineSpacing(0, 1.3f);
        box.addView(rules);
        box.addView(Ui.spacer(this, 18));

        // About
        box.addView(Ui.text(this, "About", 16, Ui.DARK, true));
        box.addView(Ui.spacer(this, 6));
        box.addView(Ui.text(this,
                "MES Canteen Food Ordering System\n" +
                "Mini Project-2 (BCPCP606), MES College of Engineering Kuttippuram\n" +
                "Version 5.1 (Firebase + test payment)",
                13, Ui.GREY, false));

        dialogOpen = true;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("⚙️ Settings")
                .setView(scroll)
                .setPositiveButton("Close", (d, w) -> dialogOpen = false)
                .setOnCancelListener(d -> dialogOpen = false)
                .create();

        btnChange.setOnClickListener(v -> {
            String oldPw = etOld.getText().toString().trim();
            String newPw = etNew.getText().toString().trim();
            if (oldPw.isEmpty() || newPw.length() < 6) {
                toast("Enter current password and a new password of 6+ characters");
                return;
            }
            btnChange.setEnabled(false);
            btnChange.setText("Updating…");
            new Thread(() -> {
                String error = null;
                try {
                    String token = Firebase.verifyPassword(userEmail, oldPw);
                    Firebase.updatePassword(token, newPw);
                } catch (Exception e) { error = DBHelper.message(e); }
                final String err = error;
                runOnUiThread(() -> {
                    btnChange.setEnabled(true);
                    btnChange.setText("Update password");
                    if (err == null) {
                        toast("Password updated ✓");
                        dialogOpen = false;
                        dialog.dismiss();
                    } else {
                        toast(err.contains("Invalid") ? "Current password is wrong" : err);
                    }
                });
            }).start();
        });

        dialog.show();
    }

    private EditText settingsInput(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setTextSize(15);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setBackground(Ui.roundedStroke(Ui.LIGHT, Color.parseColor("#E0E0E6"), 12, this));
        e.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        return e;
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }
}
