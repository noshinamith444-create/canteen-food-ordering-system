package com.mes.canteen;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Cloud data layer for the Canteen Food Ordering System (v5.1).
 *
 * Same business rules as the v4.0 SQLite prototype, but data now lives
 * in Firebase: Authentication (Email/Password) for students and Cloud
 * Firestore for users / menu_items / orders / settings, accessed with
 * plain REST calls (see Firebase.java). No SDK, no external libraries.
 *
 * Screens read from an in-memory cache that is refreshed from Firestore
 * (onResume + every few seconds), so menu, stock and orders sync
 * across phones. Writes go to Firestore on a background thread.
 */
public class DBHelper {

    public static final String[] SESSIONS = {"Breakfast", "Lunch", "Snacks"};

    public static final String STATUS_PENDING = "Pending";
    public static final String STATUS_READY = "Ready";
    public static final String STATUS_COLLECTED = "Collected and Paid";
    public static final String STATUS_CANCELLED = "Cancelled";
    public static final String STATUS_NOSHOW = "No-show";

    public static class User {
        public String id, name, email, role;
        public int strikes;
        public long blockedUntil;
    }

    public static class MenuItem {
        public String id;
        public String name, session, emoji, photoBase64;
        public double price;
        public int stock;
        public boolean isVeg = true;
        public boolean isFavourite = false;
    }

    public static class OrderItem {
        public String itemId;
        public String name;
        public double price;
        public int qty;
    }

    public static class Order {
        public String id, userId;
        public String code, session, status, itemsText, studentName, createdAt, date;
        public long createdAtMillis;
        public double total;
        // Test-mode payment (v5.1): no real money, mock checkout only.
        public String paymentStatus = "";   // "Paid (Test)" / "Refunded (Test)"
        public String paymentMethod = "";   // UPI / Card / Netbanking
        public String paymentId = "";       // pay_test_xxxxxxxxxx
        public long paidAt;
        public List<OrderItem> items = new ArrayList<>();
    }

    public static class ItemSale {
        public String name;
        public int qty;
        public double revenue;
    }

    /** Callback on the main thread; error is null on success. */
    public interface Cb { void done(String error); }
    public interface CodeCb { void done(String error, String code); }

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final ExecutorService POLL_EXEC = Executors.newSingleThreadExecutor();
    private static final java.util.concurrent.atomic.AtomicBoolean pollingInFlight =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    // ---- in-memory cache (filled by loadAll) ----
    public final List<MenuItem> menuCache = new ArrayList<>();
    public final List<Order> ordersCache = new ArrayList<>();
    public User me = null;                       // logged-in student profile
    public final Set<String> favouriteIds = new HashSet<>();
    public String overrideCache = "auto";
    public boolean loadedOnce = false;

    public DBHelper() {}

    private static void run(Runnable bg, Cb cb) {
        EXEC.execute(() -> {
            String error = null;
            try { bg.run(); }
            catch (Exception e) { error = message(e); }
            final String err = error;
            if (cb != null) MAIN.post(() -> cb.done(err));
        });
    }

    static String message(Exception e) {
        if (e instanceof Firebase.FbException) return e.getMessage();
        String m = e.getMessage();
        if (m != null && (m.contains("Unable to resolve host")
                || m.contains("failed to connect") || m.contains("timeout")
                || m.contains("Network is unreachable")))
            return "No internet connection. Check your network and try again.";
        return m == null ? "Something went wrong. Try again." : m;
    }

    // ---------- Session timings & ordering switch ----------

    public static int[] sessionWindow(String session) {
        if ("Breakfast".equals(session)) return new int[]{8 * 60, 10 * 60 + 30};
        if ("Lunch".equals(session)) return new int[]{12 * 60 + 30, 14 * 60 + 30};
        return new int[]{15 * 60 + 30, 17 * 60}; // Snacks
    }

    public static String formatMinutes(int mins) {
        int h = mins / 60, m = mins % 60;
        String ampm = h >= 12 ? "PM" : "AM";
        int h12 = h % 12 == 0 ? 12 : h % 12;
        return m == 0 ? h12 + " " + ampm
                : h12 + ":" + String.format(Locale.US, "%02d", m) + " " + ampm;
    }

    public static String sessionTimingText(String session) {
        int[] w = sessionWindow(session);
        return formatMinutes(w[0]) + " – " + formatMinutes(w[1]);
    }

    public String orderingOverride() { return overrideCache; }

    public boolean isSessionOpenNow(String session) {
        String override = orderingOverride();
        if (override.startsWith("open:")) return session.equals(override.substring(5));
        if ("closed".equals(override)) return false;
        java.util.Calendar cal = java.util.Calendar.getInstance();
        int now = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60
                + cal.get(java.util.Calendar.MINUTE);
        int[] w = sessionWindow(session);
        return now >= w[0] && now < w[1];
    }

    public String openSessionNow() {
        for (String session : SESSIONS) if (isSessionOpenNow(session)) return session;
        return null;
    }

    public String nextSessionText() {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        int now = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60
                + cal.get(java.util.Calendar.MINUTE);
        for (String session : SESSIONS) {
            int start = sessionWindow(session)[0];
            if (now < start) return session + " opens at " + formatMinutes(start);
        }
        return "Breakfast opens tomorrow at " + formatMinutes(sessionWindow("Breakfast")[0]);
    }

    public static boolean guessVeg(String name) {
        if (name == null) return true;
        String n = name.toLowerCase(Locale.US);
        return !(n.contains("chicken") || n.contains("egg") || n.contains("fish")
                || n.contains("meat") || n.contains("mutton") || n.contains("beef"));
    }

    public static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    // ---------- Loading / seeding ----------

    /**
     * Refresh menu, orders, ordering override (and my profile +
     * favourites for a student) from Firestore. Seeds the sample menu
     * the first time anyone opens the app with an empty menu.
     */
    public void loadAll(Cb cb) {
        if (!pollingInFlight.compareAndSet(false, true)) return;
        POLL_EXEC.execute(() -> {
            String error = null;
            try {
                List<Firebase.Doc> menuDocs = Firebase.list("menu_items");
                if (menuDocs.isEmpty()) {
                    seedMenu();
                    menuDocs = Firebase.list("menu_items");
                }
                List<MenuItem> menu = new ArrayList<>();
                for (Firebase.Doc d : menuDocs) {
                    if (!Firebase.getBool(d.fields, "active", true)) continue;
                    menu.add(readMenuItem(d));
                }
                List<Order> orders = new ArrayList<>();
                for (Firebase.Doc d : Firebase.list("orders")) orders.add(readOrder(d));
                Collections.sort(orders, (a, b) -> Long.compare(b.createdAtMillis, a.createdAtMillis));

                Firebase.Doc setting = Firebase.get("settings", "ordering");
                String override = setting == null ? "auto"
                        : Firebase.getStr(setting.fields, "override", "auto");

                User profile = null;
                Set<String> favs = new HashSet<>();
                if (Firebase.uid != null) {
                    Firebase.Doc u = Firebase.get("users", Firebase.uid);
                    if (u != null) {
                        profile = readUser(u);
                        favs.addAll(Firebase.getStrArray(u.fields, "favourites"));
                    }
                }
                final User p = profile;
                MAIN.post(() -> {
                    menuCache.clear(); menuCache.addAll(menu);
                    ordersCache.clear(); ordersCache.addAll(orders);
                    overrideCache = override;
                    if (p != null) me = p;
                    favouriteIds.clear(); favouriteIds.addAll(favs);
                    loadedOnce = true;
                });
            } catch (Exception e) {
                error = message(e);
            } finally {
                pollingInFlight.set(false);
            }
            final String err = error;
            if (cb != null) MAIN.post(() -> cb.done(err));
        });
    }

    private void seedMenu() throws Exception {
        Object[][] seed = {
                {"Idli Sambar (1 pc)", 15.0, "Breakfast", 120, "🥘", true},
                {"Masala Dosa", 50.0, "Breakfast", 40, "🥞", true},
                {"Puttu and Kadala", 40.0, "Breakfast", 35, "🍛", true},
                {"Chicken Biriyani", 90.0, "Lunch", 80, "🍗", false},
                {"Meals (Veg)", 60.0, "Lunch", 100, "🍱", true},
                {"Fried Rice", 70.0, "Lunch", 50, "🍚", true},
                {"Samosa (1 pc)", 10.0, "Snacks", 140, "🥟", true},
                {"Banana Fry (1 pc)", 10.0, "Snacks", 100, "🍌", true},
                {"Cutlet (1 pc)", 15.0, "Snacks", 80, "🧆", false},
        };
        for (Object[] s : seed) {
            JSONObject f = new JSONObject();
            f.put("name", Firebase.str((String) s[0]));
            f.put("price", Firebase.dbl((Double) s[1]));
            f.put("session", Firebase.str((String) s[2]));
            f.put("stock", Firebase.integer((Integer) s[3]));
            f.put("emoji", Firebase.str((String) s[4]));
            f.put("isVeg", Firebase.bool((Boolean) s[5]));
            f.put("active", Firebase.bool(true));
            Firebase.create("menu_items", f);
        }
    }

    private MenuItem readMenuItem(Firebase.Doc d) {
        MenuItem m = new MenuItem();
        m.id = d.id;
        m.name = Firebase.getStr(d.fields, "name", "");
        m.price = Firebase.getDouble(d.fields, "price", 0);
        m.session = Firebase.getStr(d.fields, "session", "Breakfast");
        m.stock = (int) Firebase.getLong(d.fields, "stock", 0);
        m.emoji = Firebase.getStr(d.fields, "emoji", "🍽️");
        m.isVeg = Firebase.getBool(d.fields, "isVeg", true);
        String photo = Firebase.getStr(d.fields, "photoBase64", "");
        m.photoBase64 = photo.isEmpty() ? null : photo;
        return m;
    }

    private User readUser(Firebase.Doc d) {
        User u = new User();
        u.id = d.id;
        u.name = Firebase.getStr(d.fields, "name", "");
        u.email = Firebase.getStr(d.fields, "email", "");
        u.role = Firebase.getStr(d.fields, "role", "student");
        u.strikes = (int) Firebase.getLong(d.fields, "strikes", 0);
        u.blockedUntil = Firebase.getLong(d.fields, "blockedUntil", 0);
        return u;
    }

    private Order readOrder(Firebase.Doc d) throws Exception {
        Order o = new Order();
        o.id = d.id;
        o.userId = Firebase.getStr(d.fields, "studentUid", "");
        o.studentName = Firebase.getStr(d.fields, "studentName", "");
        o.code = Firebase.getStr(d.fields, "pickupCode", "");
        o.session = Firebase.getStr(d.fields, "session", "");
        o.status = Firebase.getStr(d.fields, "status", STATUS_PENDING);
        o.total = Firebase.getDouble(d.fields, "total", 0);
        o.createdAtMillis = Firebase.getLong(d.fields, "createdAt", 0);
        o.date = Firebase.getStr(d.fields, "date", "");
        o.paymentStatus = Firebase.getStr(d.fields, "paymentStatus", "");
        o.paymentMethod = Firebase.getStr(d.fields, "paymentMethod", "");
        o.paymentId = Firebase.getStr(d.fields, "paymentId", "");
        o.paidAt = Firebase.getLong(d.fields, "paidAt", 0);
        o.createdAt = o.createdAtMillis > 0
                ? new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
                        .format(new Date(o.createdAtMillis))
                : o.date;
        JSONObject itemsVal = d.fields.optJSONObject("items");
        JSONArray values = itemsVal == null ? null
                : itemsVal.optJSONObject("arrayValue") == null ? null
                : itemsVal.optJSONObject("arrayValue").optJSONArray("values");
        StringBuilder sb = new StringBuilder();
        if (values != null) {
            for (int i = 0; i < values.length(); i++) {
                JSONObject map = values.getJSONObject(i).optJSONObject("mapValue");
                if (map == null) continue;
                JSONObject f = map.optJSONObject("fields");
                if (f == null) continue;
                OrderItem oi = new OrderItem();
                oi.itemId = Firebase.getStr(f, "itemId", "");
                oi.name = Firebase.getStr(f, "name", "");
                oi.price = Firebase.getDouble(f, "price", 0);
                oi.qty = (int) Firebase.getLong(f, "qty", 0);
                o.items.add(oi);
                if (sb.length() > 0) sb.append(", ");
                sb.append(oi.name).append(" x").append(oi.qty);
            }
        }
        o.itemsText = sb.toString();
        return o;
    }

    // ---------- Cache queries (same shapes the v4 screens used) ----------

    public List<MenuItem> getMenu(String session) {
        List<MenuItem> list = new ArrayList<>();
        for (MenuItem m : menuCache) {
            if (!session.equals(m.session)) continue;
            m.isFavourite = favouriteIds.contains(m.id);
            list.add(m);
        }
        Collections.sort(list, (a, b) -> {
            if (a.isFavourite != b.isFavourite) return a.isFavourite ? -1 : 1;
            return a.name.compareToIgnoreCase(b.name);
        });
        return list;
    }

    public List<MenuItem> getAllMenu() {
        List<MenuItem> list = new ArrayList<>(menuCache);
        Collections.sort(list, (a, b) -> {
            int s = a.session.compareTo(b.session);
            return s != 0 ? s : a.name.compareToIgnoreCase(b.name);
        });
        return list;
    }

    public MenuItem getMenuItem(String itemId) {
        for (MenuItem m : menuCache) if (m.id.equals(itemId)) return m;
        return null;
    }

    public List<Order> getOrdersForUser(String userId) {
        List<Order> list = new ArrayList<>();
        for (Order o : ordersCache) if (o.userId.equals(userId)) list.add(o);
        return list;
    }

    public List<Order> getAllOrders() { return new ArrayList<>(ordersCache); }

    public boolean hasActiveOrder(String userId) {
        for (Order o : ordersCache)
            if (o.userId.equals(userId)
                    && (STATUS_PENDING.equals(o.status) || STATUS_READY.equals(o.status)))
                return true;
        return false;
    }

    public int queueAhead(Order order) {
        int n = 0;
        for (Order o : ordersCache)
            if (STATUS_PENDING.equals(o.status)
                    && o.createdAtMillis < order.createdAtMillis) n++;
        return n;
    }

    public List<ItemSale> prepSummary() {
        Map<String, ItemSale> byName = new HashMap<>();
        for (Order o : ordersCache) {
            if (!STATUS_PENDING.equals(o.status)) continue;
            for (OrderItem oi : o.items) {
                ItemSale s = byName.get(oi.name);
                if (s == null) { s = new ItemSale(); s.name = oi.name; byName.put(oi.name, s); }
                s.qty += oi.qty;
            }
        }
        List<ItemSale> list = new ArrayList<>(byName.values());
        Collections.sort(list, (a, b) -> b.qty != a.qty
                ? Integer.compare(b.qty, a.qty) : a.name.compareToIgnoreCase(b.name));
        return list;
    }

    // ---------- Report (today's orders) ----------

    private boolean isToday(Order o) { return today().equals(o.date); }

    public int countOrdersByStatus(String status) {
        int n = 0;
        for (Order o : ordersCache) {
            if (!status.equals(o.status)) continue;
            // Active orders count whenever placed; finished ones are today's.
            if (STATUS_PENDING.equals(status) || STATUS_READY.equals(status) || isToday(o)) n++;
        }
        return n;
    }

    public double totalSales() {
        double v = 0;
        for (Order o : ordersCache)
            if (STATUS_COLLECTED.equals(o.status) && isToday(o)) v += o.total;
        return v;
    }

    public double salesForSession(String session) {
        double v = 0;
        for (Order o : ordersCache)
            if (STATUS_COLLECTED.equals(o.status) && isToday(o)
                    && session.equals(o.session)) v += o.total;
        return v;
    }

    public int ordersForSession(String session) {
        int n = 0;
        for (Order o : ordersCache)
            if (STATUS_COLLECTED.equals(o.status) && isToday(o)
                    && session.equals(o.session)) n++;
        return n;
    }

    /** Today's orders paid through the test checkout (not refunded). */
    public int countPaidTestToday() {
        int n = 0;
        for (Order o : ordersCache)
            if (isToday(o) && "Paid (Test)".equals(o.paymentStatus)) n++;
        return n;
    }

    public List<ItemSale> itemWiseSales() {
        Map<String, ItemSale> byName = new HashMap<>();
        for (Order o : ordersCache) {
            if (!STATUS_COLLECTED.equals(o.status) || !isToday(o)) continue;
            for (OrderItem oi : o.items) {
                ItemSale s = byName.get(oi.name);
                if (s == null) { s = new ItemSale(); s.name = oi.name; byName.put(oi.name, s); }
                s.qty += oi.qty;
                s.revenue += oi.qty * oi.price;
            }
        }
        List<ItemSale> list = new ArrayList<>(byName.values());
        Collections.sort(list, (a, b) -> Double.compare(b.revenue, a.revenue));
        return list;
    }

    // ---------- Stock writes with updateTime precondition ----------

    /**
     * Change one item's stock by delta, safely: read fresh, check, write
     * with an updateTime precondition, retry on conflict. Returns the
     * item name/price seen, or throws with a readable message.
     */
    private MenuItem adjustStock(String itemId, int delta, boolean requireEnough)
            throws Exception {
        for (int attempt = 0; attempt < 4; attempt++) {
            Firebase.Doc d = Firebase.get("menu_items", itemId);
            if (d == null || !Firebase.getBool(d.fields, "active", true))
                throw new Exception("An item in your cart is no longer available.");
            MenuItem m = readMenuItem(d);
            int newStock = m.stock + delta;
            if (requireEnough && newStock < 0)
                throw new Exception("Only " + m.stock + " portion(s) of " + m.name + " left.");
            JSONObject f = new JSONObject();
            f.put("stock", Firebase.integer(Math.max(0, newStock)));
            try {
                Firebase.patch("menu_items", itemId, f, d.updateTime);
                return m;
            } catch (Firebase.FbException e) {
                if (e.code == 400 && attempt < 3) continue; // changed under us; retry
                throw e;
            }
        }
        throw new Exception("Stock changed just now. Please try again.");
    }

    // ---------- Orders ----------

    /**
     * Place an order: re-check block/active-order/session against fresh
     * cloud data, decrement stock with preconditions (rolling back on
     * failure), then create the order document with a pickup code.
     */
    public void placeOrder(String session, Map<String, Integer> cart,
                           String paymentMethod, String paymentId, CodeCb cb) {
        EXEC.execute(() -> {
            String error = null, code = null;
            List<String> decremented = new ArrayList<>();
            try {
                if (cart.isEmpty()) throw new Exception("Cart is empty");
                // Fresh override + profile + orders for rule checks
                Firebase.Doc setting = Firebase.get("settings", "ordering");
                overrideCache = setting == null ? "auto"
                        : Firebase.getStr(setting.fields, "override", "auto");
                if (!isSessionOpenNow(session))
                    throw new Exception(session + " ordering is closed ("
                            + sessionTimingText(session) + "). " + nextSessionText() + ".");

                Firebase.Doc u = Firebase.get("users", Firebase.uid);
                User user = u == null ? me : readUser(u);
                if (user != null && user.blockedUntil > System.currentTimeMillis()) {
                    String until = new SimpleDateFormat("dd MMM, hh:mm a", Locale.US)
                            .format(new Date(user.blockedUntil));
                    throw new Exception("Ordering is blocked until " + until
                            + " because of no-show orders.");
                }
                Set<String> activeCodes = new HashSet<>();
                for (Firebase.Doc d : Firebase.list("orders")) {
                    Order o = readOrder(d);
                    if (STATUS_PENDING.equals(o.status) || STATUS_READY.equals(o.status)) {
                        if (o.code != null && !o.code.isEmpty()) activeCodes.add(o.code);
                        if (o.userId.equals(Firebase.uid))
                            throw new Exception("You already have an active order. "
                                    + "Collect or cancel it before ordering again.");
                    }
                }

                double total = 0;
                JSONArray itemsArr = new JSONArray();
                for (Map.Entry<String, Integer> e : cart.entrySet()) {
                    MenuItem m = adjustStock(e.getKey(), -e.getValue(), true);
                    decremented.add(e.getKey() + ":" + e.getValue());
                    total += m.price * e.getValue();
                    JSONObject f = new JSONObject();
                    f.put("itemId", Firebase.str(e.getKey()));
                    f.put("name", Firebase.str(m.name));
                    f.put("price", Firebase.dbl(m.price));
                    f.put("qty", Firebase.integer(e.getValue()));
                    itemsArr.put(new JSONObject().put("mapValue",
                            new JSONObject().put("fields", f)));
                }

                Random rng = new Random();
                for (int attempt = 0; attempt < 50; attempt++) {
                    String candidate = "A-" + (100 + rng.nextInt(900));
                    if (!activeCodes.contains(candidate)) { code = candidate; break; }
                }
                if (code == null) code = "A-" + (1000 + rng.nextInt(9000));
                JSONObject f = new JSONObject();
                f.put("studentUid", Firebase.str(Firebase.uid));
                f.put("studentName", Firebase.str(user == null ? "" : user.name));
                f.put("items", new JSONObject().put("arrayValue",
                        new JSONObject().put("values", itemsArr)));
                f.put("total", Firebase.dbl(total));
                f.put("status", Firebase.str(STATUS_PENDING));
                f.put("pickupCode", Firebase.str(code));
                f.put("session", Firebase.str(session));
                f.put("createdAt", Firebase.integer(System.currentTimeMillis()));
                f.put("date", Firebase.str(today()));
                // Pay-first (test mode): payment already "succeeded" in the
                // mock checkout before this order document is created.
                f.put("paymentStatus", Firebase.str("Paid (Test)"));
                f.put("paymentMethod", Firebase.str(paymentMethod));
                f.put("paymentId", Firebase.str(paymentId));
                f.put("paidAt", Firebase.integer(System.currentTimeMillis()));
                Firebase.create("orders", f);
            } catch (Exception e) {
                error = message(e);
                // Roll back any stock already decremented
                for (String s : decremented) {
                    try {
                        String[] parts = s.split(":");
                        adjustStock(parts[0], Integer.parseInt(parts[1]), false);
                    } catch (Exception ignored) {}
                }
            }
            final String err = error, c = code;
            MAIN.post(() -> cb.done(err, c));
        });
    }

    /** Student cancels while Pending: quantity returns to stock and
     *  the test payment is marked refunded. */
    public void cancelOrder(Order order, Cb cb) {
        run(() -> {
            try {
                Firebase.Doc d = Firebase.get("orders", order.id);
                if (d == null) throw new Exception("Order not found.");
                Order fresh = readOrder(d);
                if (!STATUS_PENDING.equals(fresh.status))
                    throw new Exception("This order can no longer be cancelled.");
                for (OrderItem oi : fresh.items) {
                    try { adjustStock(oi.itemId, oi.qty, false); }
                    catch (Exception ignored) {} // item may have been deleted
                }
                JSONObject f = new JSONObject();
                f.put("status", Firebase.str(STATUS_CANCELLED));
                if ("Paid (Test)".equals(fresh.paymentStatus))
                    f.put("paymentStatus", Firebase.str("Refunded (Test)"));
                Firebase.patch("orders", order.id, f, null);
            } catch (Exception e) { throw new RuntimeException(message(e)); }
        }, cb);
    }

    public void updateOrderStatus(String orderId, String status, Cb cb) {
        run(() -> {
            try {
                JSONObject f = new JSONObject();
                f.put("status", Firebase.str(status));
                Firebase.patch("orders", orderId, f, null);
            } catch (Exception e) { throw new RuntimeException(message(e)); }
        }, cb);
    }

    /**
     * Manager marks a Ready order as no-show. Stock is NOT returned
     * (food prepared = wastage). Strike: 2nd blocks 3 days, 3rd+ 7 days.
     */
    public void markNoShow(Order order, Cb cb) {
        run(() -> {
            try {
                JSONObject f = new JSONObject();
                f.put("status", Firebase.str(STATUS_NOSHOW));
                Firebase.patch("orders", order.id, f, null);

                Firebase.Doc u = Firebase.get("users", order.userId);
                if (u != null) {
                    User user = readUser(u);
                    int strikes = user.strikes + 1;
                    long blockedUntil = user.blockedUntil;
                    long day = 24L * 60L * 60L * 1000L;
                    if (strikes == 2) blockedUntil = System.currentTimeMillis() + 3 * day;
                    if (strikes >= 3) blockedUntil = System.currentTimeMillis() + 7 * day;
                    JSONObject uf = new JSONObject();
                    uf.put("strikes", Firebase.integer(strikes));
                    uf.put("blockedUntil", Firebase.integer(blockedUntil));
                    Firebase.patch("users", order.userId, uf, null);
                }
            } catch (Exception e) { throw new RuntimeException(message(e)); }
        }, cb);
    }

    // ---------- Menu management (admin) ----------

    public void addMenuItem(String name, double price, String session, int stock,
                            String photoBase64, boolean isVeg, Cb cb) {
        run(() -> {
            try {
                JSONObject f = new JSONObject();
                f.put("name", Firebase.str(name));
                f.put("price", Firebase.dbl(price));
                f.put("session", Firebase.str(session));
                f.put("stock", Firebase.integer(Math.max(0, stock)));
                f.put("emoji", Firebase.str("🍽️"));
                f.put("isVeg", Firebase.bool(isVeg));
                f.put("active", Firebase.bool(true));
                if (photoBase64 != null) f.put("photoBase64", Firebase.str(photoBase64));
                Firebase.create("menu_items", f);
            } catch (Exception e) { throw new RuntimeException(message(e)); }
        }, cb);
    }

    public void updateMenuItem(String itemId, String name, double price,
                               boolean isVeg, Cb cb) {
        run(() -> {
            try {
                JSONObject f = new JSONObject();
                f.put("name", Firebase.str(name.trim()));
                f.put("price", Firebase.dbl(price));
                f.put("isVeg", Firebase.bool(isVeg));
                Firebase.patch("menu_items", itemId, f, null);
            } catch (Exception e) { throw new RuntimeException(message(e)); }
        }, cb);
    }

    public void updateMenuPhoto(String itemId, String photoBase64, Cb cb) {
        run(() -> {
            try {
                JSONObject f = new JSONObject();
                f.put("photoBase64", Firebase.str(photoBase64));
                Firebase.patch("menu_items", itemId, f, null);
            } catch (Exception e) { throw new RuntimeException(message(e)); }
        }, cb);
    }

    public void deleteMenuItem(String itemId, Cb cb) {
        run(() -> {
            try {
                JSONObject f = new JSONObject();
                f.put("active", Firebase.bool(false));
                Firebase.patch("menu_items", itemId, f, null);
            } catch (Exception e) { throw new RuntimeException(message(e)); }
        }, cb);
    }

    public void changeStock(String itemId, int delta, Cb cb) {
        run(() -> {
            try { adjustStock(itemId, delta, false); }
            catch (Exception e) { throw new RuntimeException(message(e)); }
        }, cb);
    }

    public void setStock(String itemId, int stock, Cb cb) {
        run(() -> {
            try {
                for (int attempt = 0; attempt < 4; attempt++) {
                    Firebase.Doc d = Firebase.get("menu_items", itemId);
                    if (d == null) throw new Exception("Item not found.");
                    JSONObject f = new JSONObject();
                    f.put("stock", Firebase.integer(Math.max(0, stock)));
                    try {
                        Firebase.patch("menu_items", itemId, f, d.updateTime);
                        return;
                    } catch (Firebase.FbException e) {
                        if (e.code != 400 || attempt == 3) throw e;
                    }
                }
            } catch (Exception e) { throw new RuntimeException(message(e)); }
        }, cb);
    }

    public void setOrderingOverride(String value, Cb cb) {
        overrideCache = value;
        run(() -> {
            try {
                JSONObject f = new JSONObject();
                f.put("override", Firebase.str(value));
                Firebase.set("settings", "ordering", f);
            } catch (Exception e) { throw new RuntimeException(message(e)); }
        }, cb);
    }

    // ---------- Favourites (stored in the student's user doc) ----------

    public void toggleFavourite(String itemId, Cb cb) {
        boolean nowFav = !favouriteIds.contains(itemId);
        if (nowFav) favouriteIds.add(itemId); else favouriteIds.remove(itemId);
        run(() -> {
            try {
                JSONObject f = new JSONObject();
                f.put("favourites", Firebase.strArray(new ArrayList<>(favouriteIds)));
                Firebase.patch("users", Firebase.uid, f, null);
            } catch (Exception e) {
                MAIN.post(() -> {
                    if (nowFav) favouriteIds.remove(itemId); else favouriteIds.add(itemId);
                });
                throw new RuntimeException(message(e));
            }
        }, cb);
    }
}
