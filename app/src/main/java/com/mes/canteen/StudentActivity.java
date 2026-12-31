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
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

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

    private DBHelper db;
    private long userId;
    private String userName;
    private String session;
    private String search = "";
    private final Map<Long, Integer> cart = new HashMap<>();
    private LinearLayout root, menuBox, ordersBox, chipsBox, bannerBox, filterBox;
    private String vegFilter = "All"; // All / Veg / Non-veg
    private TextView cartText;
    private Button cartButton;
    private FrameLayout cartBar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        db = new DBHelper(this);
        userId = getIntent().getLongExtra("user_id", -1);
        userName = getIntent().getStringExtra("user_name");
        session = sessionForNow();
        buildUi();
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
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
        root.setPadding(0, 0, 0, Ui.dp(this, 96));
        scroll.addView(root);
        outer.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- Header (gradient, like food apps) ----
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackground(Ui.headerGradient());
        header.setPadding(Ui.dp(this, 20), Ui.dp(this, 28), Ui.dp(this, 20), Ui.dp(this, 20));

        LinearLayout topRow = Ui.row(this);
        TextView hi = Ui.text(this, "Hi, " + (userName == null ? "Student" : userName) + " 👋", 20, Ui.WHITE, true);
        hi.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        topRow.addView(hi);
        TextView logout = Ui.text(this, "Logout", 13, Ui.WHITE, true);
        logout.setBackground(Ui.rounded(Color.parseColor("#33FFFFFF"), 20, this));
        logout.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        logout.setOnClickListener(v -> {
            startActivity(new Intent(this, MainActivity.class));
            finish();
        });
        TextView settings = Ui.text(this, "⚙️", 16, Ui.WHITE, true);
        settings.setBackground(Ui.rounded(Color.parseColor("#33FFFFFF"), 20, this));
        settings.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        LinearLayout.LayoutParams setLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        setLp.setMargins(0, 0, Ui.dp(this, 10), 0);
        settings.setLayoutParams(setLp);
        settings.setOnClickListener(v -> showSettings());
        topRow.addView(settings);
        topRow.addView(logout);
        header.addView(topRow);
        header.addView(Ui.text(this, "MES Canteen • Pay at counter • No online payment", 13,
                Color.parseColor("#FFE9E9"), false));
        header.addView(Ui.spacer(this, 14));

        EditText searchBox = new EditText(this);
        searchBox.setHint("Search biriyani, dosa, samosa…");
        searchBox.setSingleLine(true);
        searchBox.setTextSize(15);
        searchBox.setBackground(Ui.rounded(Ui.WHITE, 12, this));
        searchBox.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        searchBox.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                search = s.toString().trim().toLowerCase();
                renderMenu();
            }
            public void afterTextChanged(Editable s) {}
        });
        header.addView(searchBox);
        root.addView(header);

        // ---- Session chips ----
        chipsBox = Ui.row(this);
        chipsBox.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 4));
        root.addView(chipsBox);

        filterBox = Ui.row(this);
        filterBox.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 2));
        root.addView(filterBox);

        bannerBox = new LinearLayout(this);
        bannerBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(bannerBox);

        menuBox = new LinearLayout(this);
        menuBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(menuBox);

        TextView ordersTitle = Ui.text(this, "My orders", 18, Ui.DARK, true);
        ordersTitle.setPadding(Ui.dp(this, 20), Ui.dp(this, 18), Ui.dp(this, 20), Ui.dp(this, 2));
        root.addView(ordersTitle);

        ordersBox = new LinearLayout(this);
        ordersBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(ordersBox);

        // ---- Sticky cart bar ----
        cartBar = new FrameLayout(this);
        cartBar.setBackground(Ui.rounded(Ui.GREEN, 16, this));
        cartBar.setElevation(Ui.dp(this, 8));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 64));
        clp.gravity = Gravity.BOTTOM;
        clp.setMargins(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 16));
        cartBar.setLayoutParams(clp);

        LinearLayout cartRow = Ui.row(this);
        cartRow.setPadding(Ui.dp(this, 18), 0, Ui.dp(this, 10), 0);
        cartText = Ui.text(this, "", 15, Ui.WHITE, true);
        cartText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        cartRow.addView(cartText);
        cartButton = new Button(this);
        cartButton.setText("Place order →");
        cartButton.setTextColor(Ui.GREEN);
        cartButton.setAllCaps(false);
        cartButton.setBackground(Ui.rounded(Ui.WHITE, 12, this));
        cartButton.setOnClickListener(v -> confirmOrder());
        cartRow.addView(cartButton);
        cartBar.addView(cartRow);
        cartBar.setVisibility(View.GONE);
        outer.addView(cartBar);

        setContentView(outer);
    }

    private void refresh() {
        renderBanner();
        renderChips();
        renderFilters();
        renderMenu();
        renderOrders();
        renderCartBar();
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
            color = Ui.PRIMARY;
        } else {
            msg = "🔴 " + session + " is closed (" + DBHelper.sessionTimingText(session) +
                    ") • " + db.nextSessionText();
            color = Ui.PRIMARY;
        }
        TextView banner = Ui.text(this, msg, 13, color, true);
        banner.setGravity(Gravity.CENTER);
        banner.setBackground(Ui.rounded(Color.argb(28, Color.red(color),
                Color.green(color), Color.blue(color)), 12, this));
        banner.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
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
            TextView chip = Ui.text(this, icons[i], 13, selected ? Ui.WHITE : Ui.DARK, true);
            chip.setSingleLine(true);
            chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            chip.setBackground(selected ? Ui.rounded(Ui.PRIMARY, 24, this)
                    : Ui.roundedStroke(Ui.WHITE, Color.parseColor("#E0E0E6"), 24, this));
            chip.setPadding(Ui.dp(this, 12), Ui.dp(this, 9), Ui.dp(this, 12), Ui.dp(this, 9));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 10), 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                if (!s.equals(session)) {
                    session = s;
                    cart.clear();
                    refresh();
                }
            });
            chipsBox.addView(chip);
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
        List<DBHelper.MenuItem> items = db.getMenu(session, userId);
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

        row.addView(Ui.foodImage(this, item, 104, 104));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        ilp.setMargins(Ui.dp(this, 14), 0, 0, 0);
        info.setLayoutParams(ilp);

        LinearLayout nameRow = Ui.row(this);
        TextView nameView = Ui.text(this, item.name, 16, Ui.DARK, true);
        nameView.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        nameRow.addView(nameView);
        TextView heart = Ui.text(this, item.isFavourite ? "♥" : "♡", 22,
                item.isFavourite ? Ui.PRIMARY : Ui.GREY, true);
        heart.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 2), 0);
        heart.setOnClickListener(v -> {
            boolean nowFav = db.toggleFavourite(userId, item.id);
            toast(nowFav ? item.name + " added to favourites ♥"
                    : item.name + " removed from favourites");
            renderMenu();
        });
        nameRow.addView(heart);
        info.addView(nameRow);
        info.addView(Ui.text(this,
                (item.isVeg ? "🟢 Veg" : "🔴 Non-veg") + "  •  " +
                        Ui.rupees(item.price) + "  •  pay at counter", 14, Ui.GREY, false));
        info.addView(Ui.spacer(this, 6));

        if (item.stock <= 0) {
            info.addView(Ui.pill(this, "SOLD OUT", Color.parseColor("#FDE8E8"), Ui.PRIMARY));
        } else if (item.stock <= 5) {
            info.addView(Ui.pill(this, "🔥 Only " + item.stock + " left!", Color.parseColor("#FDE8E8"), Ui.PRIMARY));
        } else if (item.stock <= 10) {
            info.addView(Ui.pill(this, "Only " + item.stock + " left!", Color.parseColor("#FFF1E0"), Ui.ORANGE));
        } else {
            info.addView(Ui.pill(this, item.stock + " portions left", Color.parseColor("#E6F4EA"), Ui.GREEN));
        }
        row.addView(info);

        // ADD button / quantity stepper (like Zomato)
        int qty = cart.containsKey(item.id) ? cart.get(item.id) : 0;
        if (!db.isSessionOpenNow(session)) {
            row.addView(Ui.pill(this, "Closed", Color.parseColor("#EEEEF2"), Ui.GREY));
        } else if (item.stock > 0) {
            if (qty == 0) {
                TextView add = Ui.text(this, "ADD +", 15, Ui.GREEN, true);
                add.setGravity(Gravity.CENTER);
                add.setBackground(Ui.roundedStroke(Color.parseColor("#E6F4EA"), Ui.GREEN, 10, this));
                add.setPadding(Ui.dp(this, 18), Ui.dp(this, 9), Ui.dp(this, 18), Ui.dp(this, 9));
                add.setOnClickListener(v -> changeQty(item, 1));
                row.addView(add);
            } else {
                LinearLayout stepper = Ui.row(this);
                stepper.setBackground(Ui.rounded(Ui.GREEN, 10, this));
                stepper.addView(stepBtn("−", v -> changeQty(item, -1)));
                TextView q = Ui.text(this, String.valueOf(qty), 16, Ui.WHITE, true);
                q.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
                stepper.addView(q);
                stepper.addView(stepBtn("+", v -> changeQty(item, 1)));
                row.addView(stepper);
            }
        }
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
        if (qty > 2) {
            toast("Max 2 portions per item (fake-booking rule)");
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
        cartText.setText(cartCount() + " item(s)  •  " + Ui.rupees(cartTotal()) + "\nPay at counter");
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
          .append("\nPay cash/UPI at the counter when you collect.")
          .append("\n\nNote: if you don't collect, you get a no-show strike.");

        new AlertDialog.Builder(this)
                .setTitle("Confirm " + session + " order")
                .setMessage(sb.toString())
                .setPositiveButton("Place order", (d, w) -> placeOrder())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void placeOrder() {
        String result = db.placeOrder(userId, session, cart);
        if (result.startsWith("ERROR:")) {
            toast(result.substring(6).trim());
            return;
        }
        cart.clear();
        refresh();
        new AlertDialog.Builder(this)
                .setTitle("Order placed 🎉")
                .setMessage("Your pickup code is " + result +
                        "\n\nShow this code at the counter and pay " +
                        "when the status becomes Ready.")
                .setPositiveButton("OK", null)
                .show();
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
            card.addView(Ui.spacer(this, 10));
            card.addView(timeline(o.status));
            if (DBHelper.STATUS_PENDING.equals(o.status)) {
                int ahead = db.queueAhead(o.id);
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
                cancel.setOnClickListener(v -> new AlertDialog.Builder(this)
                        .setTitle("Cancel this order?")
                        .setMessage("The quantity will return to stock.")
                        .setPositiveButton("Yes, cancel", (d, w) -> {
                            db.cancelOrder(o.id);
                            refresh();
                            toast("Order cancelled");
                        })
                        .setNegativeButton("No", null)
                        .show());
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
     *  rules as normal ordering: session open, stock, max 2 per item,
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
        for (DBHelper.OrderItem oi : db.getOrderItems(o.id)) {
            DBHelper.MenuItem item = db.getMenuItem(oi.itemId);
            if (item == null || !o.session.equals(item.session)) {
                skipped.append(oi.name).append(" (no longer on menu), ");
                continue;
            }
            int existing = cart.containsKey(item.id) ? cart.get(item.id) : 0;
            int canAdd = Math.min(oi.qty, Math.min(2 - existing, item.stock - existing));
            if (canAdd <= 0) {
                skipped.append(item.name).append(item.stock <= 0
                        ? " (sold out), " : " (max 2 / low stock), ");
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
                    "\nTap Place order when ready.");
        }
    }

    private String trimList(StringBuilder sb) {
        String t = sb.toString().trim();
        return t.endsWith(",") ? t.substring(0, t.length() - 1) : t;
    }

    /** Settings: profile, strike status, change password, rules, about. */
    private void showSettings() {
        DBHelper.User user = db.getUser(userId);
        ScrollView scroll = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 22), Ui.dp(this, 10), Ui.dp(this, 22), Ui.dp(this, 10));
        scroll.addView(box);

        // Profile
        box.addView(Ui.text(this, "👤  " + (user == null ? userName : user.name), 18, Ui.DARK, true));
        box.addView(Ui.text(this, user == null ? "" : user.email, 14, Ui.GREY, false));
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
        EditText etNew = settingsInput("New password (min 4 characters)");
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
                "1. Order from the current session menu.\n" +
                "2. You get a pickup code, e.g. A-903.\n" +
                "3. When status is Ready, show the code at the counter and pay there. No online payment.\n" +
                "4. One active order at a time, max 2 of any item.\n" +
                "5. You can cancel free while Pending. After Ready, not collecting = no-show strike.",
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
                "Version 4.0",
                13, Ui.GREY, false));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("⚙️ Settings")
                .setView(scroll)
                .setPositiveButton("Close", null)
                .create();

        btnChange.setOnClickListener(v -> {
            String oldPw = etOld.getText().toString().trim();
            String newPw = etNew.getText().toString().trim();
            if (oldPw.isEmpty() || newPw.length() < 4) {
                toast("Enter current password and a new password of 4+ characters");
                return;
            }
            if (db.changePassword(userId, oldPw, newPw)) {
                toast("Password updated ✓");
                dialog.dismiss();
            } else {
                toast("Current password is wrong");
            }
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
