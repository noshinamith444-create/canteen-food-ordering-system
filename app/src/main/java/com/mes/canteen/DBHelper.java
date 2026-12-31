package com.mes.canteen;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Local database for the Canteen Food Ordering System.
 *
 * Simple version: SQLite on the phone, no server and no framework.
 * For the final project this layer can be replaced with Firebase
 * Authentication + Cloud Firestore as written in the proposal.
 */
public class DBHelper extends SQLiteOpenHelper {

    private static final String DB_NAME = "canteen.db";
    private static final int DB_VERSION = 7;

    public static final String[] SESSIONS = {"Breakfast", "Lunch", "Snacks"};

    public static final String STATUS_PENDING = "Pending";
    public static final String STATUS_READY = "Ready";
    public static final String STATUS_COLLECTED = "Collected and Paid";
    public static final String STATUS_CANCELLED = "Cancelled";
    public static final String STATUS_NOSHOW = "No-show";

    public static class User {
        public long id;
        public String name, email, role;
        public int strikes;
        public long blockedUntil;
    }

    public static class MenuItem {
        public long id;
        public String name, session, imagePath, emoji;
        public double price;
        public int stock;
        public boolean isVeg = true;
        public boolean isFavourite = false; // filled when a student id is given
    }

    /** One line of an order (used for reorder). */
    public static class OrderItem {
        public long itemId;
        public String name;
        public double price;
        public int qty;
    }

    public static class Order {
        public long id, userId;
        public String code, session, status, itemsText, studentName, createdAt;
        public double total;
    }

    /** One row of the item-wise sales report. */
    public static class ItemSale {
        public String name;
        public int qty;
        public double revenue;
    }

    public DBHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE users (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, email TEXT UNIQUE, " +
                "password TEXT, role TEXT, strikes INTEGER DEFAULT 0, blocked_until INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE menu_items (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, price REAL, " +
                "session TEXT, stock INTEGER DEFAULT 0, active INTEGER DEFAULT 1, image_path TEXT, emoji TEXT, is_veg INTEGER DEFAULT 1)");
        db.execSQL("CREATE TABLE orders (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, code TEXT, user_id INTEGER, " +
                "session TEXT, total REAL, status TEXT, created_at TEXT)");
        db.execSQL("CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT)");
        db.execSQL("CREATE TABLE favourites (user_id INTEGER, item_id INTEGER, " +
                "PRIMARY KEY (user_id, item_id))");
        db.execSQL("CREATE TABLE order_items (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, order_id INTEGER, item_id INTEGER, " +
                "name TEXT, price REAL, qty INTEGER)");

        // Demo admin account
        ContentValues admin = new ContentValues();
        admin.put("name", "Canteen Manager");
        admin.put("email", "admin@canteen");
        admin.put("password", "admin123");
        admin.put("role", "admin");
        db.insert("users", null, admin);

        // Sample menu so the app works immediately in a demo
        seedItem(db, "Idli Sambar (1 pc)", 15, "Breakfast", 120, null, "🥘");
        seedItem(db, "Masala Dosa", 50, "Breakfast", 40, null, "🥞");
        seedItem(db, "Puttu and Kadala", 40, "Breakfast", 35, null, "🍛");
        seedItem(db, "Chicken Biriyani", 90, "Lunch", 80, null, "🍗");
        seedItem(db, "Meals (Veg)", 60, "Lunch", 100, null, "🍱");
        seedItem(db, "Fried Rice", 70, "Lunch", 50, null, "🍚");
        seedItem(db, "Samosa (1 pc)", 10, "Snacks", 140, null, "🥟");
        seedItem(db, "Banana Fry (1 pc)", 10, "Snacks", 100, null, "🍌");
        seedItem(db, "Cutlet (1 pc)", 15, "Snacks", 80, null, "🧆");
    }

    private void seedItem(SQLiteDatabase db, String name, double price, String session,
                          int stock, String imagePath, String emoji) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("price", price);
        v.put("session", session);
        v.put("stock", stock);
        v.put("active", 1);
        v.put("image_path", imagePath);
        v.put("emoji", emoji);
        v.put("is_veg", guessVeg(name) ? 1 : 0);
        db.insert("menu_items", null, v);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // v2: menu item photos. Keep existing users, orders and menu.
        if (oldVersion < 2) {
            try { db.execSQL("ALTER TABLE menu_items ADD COLUMN image_path TEXT"); } catch (Exception ignored) {}
            try { db.execSQL("ALTER TABLE menu_items ADD COLUMN emoji TEXT"); } catch (Exception ignored) {}
            db.execSQL("UPDATE menu_items SET emoji = '🍽️' WHERE emoji IS NULL");
        }
        // v3: banana fry is sold per piece, not as a 2-piece pack
        if (oldVersion < 3) {
            db.execSQL("UPDATE menu_items SET name = 'Banana Fry (1 pc)', price = 10, " +
                    "stock = stock * 2 WHERE name = 'Banana Fry (2 pc)'");
        }
        // v4: idli sambar is also sold per piece
        if (oldVersion < 4) {
            db.execSQL("UPDATE menu_items SET name = 'Idli Sambar (1 pc)', price = 15, " +
                    "stock = stock * 2 WHERE name = 'Idli Sambar (2 pc)'");
        }
        // v6: ordering settings (auto / open / closed override)
        if (oldVersion < 6) {
            db.execSQL("CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT)");
        }
        // v5: samosa and cutlet are also sold per piece
        if (oldVersion < 5) {
            db.execSQL("UPDATE menu_items SET name = 'Samosa (1 pc)', price = 10, " +
                    "stock = stock * 2 WHERE name = 'Samosa (2 pc)'");
            db.execSQL("UPDATE menu_items SET name = 'Cutlet (1 pc)', price = 15, " +
                    "stock = stock * 2 WHERE name = 'Cutlet (2 pc)'");
        }
        // v7: veg/non-veg flag + per-student favourites. Existing data kept.
        if (oldVersion < 7) {
            try { db.execSQL("ALTER TABLE menu_items ADD COLUMN is_veg INTEGER DEFAULT 1"); } catch (Exception ignored) {}
            db.execSQL("CREATE TABLE IF NOT EXISTS favourites (user_id INTEGER, item_id INTEGER, " +
                    "PRIMARY KEY (user_id, item_id))");
            String[] nonVeg = {"chicken", "egg", "fish", "meat", "mutton", "beef"};
            for (String word : nonVeg) {
                db.execSQL("UPDATE menu_items SET is_veg = 0 WHERE LOWER(name) LIKE ?",
                        new Object[]{"%" + word + "%"});
            }
        }
    }

    /** Default veg guess from the item name (manager can override). */
    public static boolean guessVeg(String name) {
        if (name == null) return true;
        String n = name.toLowerCase(Locale.US);
        return !(n.contains("chicken") || n.contains("egg") || n.contains("fish")
                || n.contains("meat") || n.contains("mutton") || n.contains("beef"));
    }

    // ---------- Session timings & ordering switch ----------

    /** Session windows in minutes from midnight: Breakfast 8:00-10:30,
     *  Lunch 12:30-14:30, Snacks 15:30-17:00 (actual canteen timings). */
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

    public String getSetting(String key, String fallback) {
        try {
            Cursor c = getReadableDatabase().rawQuery(
                    "SELECT value FROM settings WHERE key = ?", new String[]{key});
            String v = c.moveToFirst() ? c.getString(0) : fallback;
            c.close();
            return v == null ? fallback : v;
        } catch (Exception e) {
            return fallback;
        }
    }

    public void setSetting(String key, String value) {
        getWritableDatabase().execSQL(
                "CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT)");
        ContentValues v = new ContentValues();
        v.put("key", key);
        v.put("value", value);
        getWritableDatabase().insertWithOnConflict("settings", null, v,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** Manager override: "auto" (follow timings), "closed" (close ordering
     *  early), or "open:Breakfast" / "open:Lunch" / "open:Snacks" to force
     *  exactly one session open (demo/testing). */
    public String orderingOverride() {
        return getSetting("ordering_override", "auto");
    }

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

    /** The session open right now, or null if canteen is closed. */
    public String openSessionNow() {
        for (String session : SESSIONS) if (isSessionOpenNow(session)) return session;
        return null;
    }

    /** Next session that will open, e.g. "Lunch opens at 12:30 PM". */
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

    // ---------- Users ----------

    public boolean registerStudent(String name, String email, String password) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("email", email.toLowerCase(Locale.US));
        v.put("password", password);
        v.put("role", "student");
        long id = getWritableDatabase().insert("users", null, v);
        return id != -1;
    }

    public User login(String email, String password) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, name, email, role, strikes, blocked_until FROM users " +
                        "WHERE email = ? AND password = ?",
                new String[]{email.toLowerCase(Locale.US), password});
        User u = null;
        if (c.moveToFirst()) {
            u = new User();
            u.id = c.getLong(0);
            u.name = c.getString(1);
            u.email = c.getString(2);
            u.role = c.getString(3);
            u.strikes = c.getInt(4);
            u.blockedUntil = c.getLong(5);
        }
        c.close();
        return u;
    }

    /** Returns true if the old password matched and the new one was saved. */
    public boolean changePassword(long userId, String oldPassword, String newPassword) {
        ContentValues v = new ContentValues();
        v.put("password", newPassword);
        int rows = getWritableDatabase().update("users", v,
                "id = ? AND password = ?",
                new String[]{String.valueOf(userId), oldPassword});
        return rows > 0;
    }

    public User getUser(long userId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, name, email, role, strikes, blocked_until FROM users WHERE id = ?",
                new String[]{String.valueOf(userId)});
        User u = null;
        if (c.moveToFirst()) {
            u = new User();
            u.id = c.getLong(0);
            u.name = c.getString(1);
            u.email = c.getString(2);
            u.role = c.getString(3);
            u.strikes = c.getInt(4);
            u.blockedUntil = c.getLong(5);
        }
        c.close();
        return u;
    }

    // ---------- Menu ----------

    public List<MenuItem> getMenu(String session) {
        return getMenu(session, -1);
    }

    /** Menu for a session; when userId >= 0, that student's favourites
     *  are marked and sorted to the top of the session. */
    public List<MenuItem> getMenu(String session, long userId) {
        List<MenuItem> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT m.id, m.name, m.price, m.session, m.stock, m.image_path, m.emoji, " +
                        "m.is_veg, (f.item_id IS NOT NULL) FROM menu_items m " +
                        "LEFT JOIN favourites f ON f.item_id = m.id AND f.user_id = ? " +
                        "WHERE m.session = ? AND m.active = 1 " +
                        "ORDER BY (f.item_id IS NOT NULL) DESC, m.name",
                new String[]{String.valueOf(userId), session});
        while (c.moveToNext()) list.add(readMenuItem(c));
        c.close();
        return list;
    }

    public List<MenuItem> getAllMenu() {
        List<MenuItem> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, name, price, session, stock, image_path, emoji, is_veg, 0 " +
                        "FROM menu_items WHERE active = 1 ORDER BY session, name", null);
        while (c.moveToNext()) list.add(readMenuItem(c));
        c.close();
        return list;
    }

    private MenuItem readMenuItem(Cursor c) {
        MenuItem m = new MenuItem();
        m.id = c.getLong(0);
        m.name = c.getString(1);
        m.price = c.getDouble(2);
        m.session = c.getString(3);
        m.stock = c.getInt(4);
        m.imagePath = c.getString(5);
        m.emoji = c.getString(6);
        m.isVeg = c.isNull(7) || c.getInt(7) != 0;
        m.isFavourite = !c.isNull(8) && c.getInt(8) != 0;
        return m;
    }

    public MenuItem getMenuItem(long itemId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, name, price, session, stock, image_path, emoji, is_veg, 0 " +
                        "FROM menu_items WHERE id = ? AND active = 1",
                new String[]{String.valueOf(itemId)});
        MenuItem m = c.moveToFirst() ? readMenuItem(c) : null;
        c.close();
        return m;
    }

    /** Toggle a student's favourite. Returns true if now favourited. */
    public boolean toggleFavourite(long userId, long itemId) {
        SQLiteDatabase db = getWritableDatabase();
        Cursor c = db.rawQuery("SELECT 1 FROM favourites WHERE user_id = ? AND item_id = ?",
                new String[]{String.valueOf(userId), String.valueOf(itemId)});
        boolean exists = c.moveToFirst();
        c.close();
        if (exists) {
            db.delete("favourites", "user_id = ? AND item_id = ?",
                    new String[]{String.valueOf(userId), String.valueOf(itemId)});
            return false;
        }
        ContentValues v = new ContentValues();
        v.put("user_id", userId);
        v.put("item_id", itemId);
        db.insert("favourites", null, v);
        return true;
    }

    public void addMenuItem(String name, double price, String session, int stock,
                            String imagePath, String emoji) {
        addMenuItem(name, price, session, stock, imagePath, emoji, guessVeg(name));
    }

    public void addMenuItem(String name, double price, String session, int stock,
                            String imagePath, String emoji, boolean isVeg) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("price", price);
        v.put("session", session);
        v.put("stock", stock);
        v.put("active", 1);
        v.put("image_path", imagePath);
        v.put("emoji", emoji);
        v.put("is_veg", isVeg ? 1 : 0);
        getWritableDatabase().insert("menu_items", null, v);
    }

    /**
     * Edit an existing item's name and price. Session, stock and photo
     * stay unchanged. Past orders keep their own saved name/price in
     * order_items, so old orders and sales are not affected.
     * Returns true if the item was updated.
     */
    public boolean updateMenuItem(long itemId, String name, double price) {
        if (name == null || name.trim().isEmpty() || price <= 0) return false;
        ContentValues v = new ContentValues();
        v.put("name", name.trim());
        v.put("price", price);
        int rows = getWritableDatabase().update("menu_items", v, "id = ?",
                new String[]{String.valueOf(itemId)});
        return rows > 0;
    }

    /** Edit name, price and veg/non-veg together. */
    public boolean updateMenuItem(long itemId, String name, double price, boolean isVeg) {
        if (!updateMenuItem(itemId, name, price)) return false;
        ContentValues v = new ContentValues();
        v.put("is_veg", isVeg ? 1 : 0);
        getWritableDatabase().update("menu_items", v, "id = ?",
                new String[]{String.valueOf(itemId)});
        return true;
    }

    public void updateMenuImage(long itemId, String imagePath) {
        ContentValues v = new ContentValues();
        v.put("image_path", imagePath);
        getWritableDatabase().update("menu_items", v, "id = ?",
                new String[]{String.valueOf(itemId)});
    }

    public void deleteMenuItem(long itemId) {
        ContentValues v = new ContentValues();
        v.put("active", 0);
        getWritableDatabase().update("menu_items", v, "id = ?",
                new String[]{String.valueOf(itemId)});
    }

    public int countOrdersByStatus(String status) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM orders WHERE status = ?", new String[]{status});
        int n = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return n;
    }

    public double salesForSession(String session) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COALESCE(SUM(total), 0) FROM orders WHERE status = ? AND session = ?",
                new String[]{STATUS_COLLECTED, session});
        double v = c.moveToFirst() ? c.getDouble(0) : 0;
        c.close();
        return v;
    }

    public int ordersForSession(String session) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM orders WHERE status = ? AND session = ?",
                new String[]{STATUS_COLLECTED, session});
        int n = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return n;
    }

    public double totalSales() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COALESCE(SUM(total), 0) FROM orders WHERE status = ?",
                new String[]{STATUS_COLLECTED});
        double v = c.moveToFirst() ? c.getDouble(0) : 0;
        c.close();
        return v;
    }

    public void changeStock(long itemId, int delta) {
        getWritableDatabase().execSQL(
                "UPDATE menu_items SET stock = MAX(0, stock + ?) WHERE id = ?",
                new Object[]{delta, itemId});
    }

    public void setStock(long itemId, int stock) {
        ContentValues v = new ContentValues();
        v.put("stock", Math.max(0, stock));
        getWritableDatabase().update("menu_items", v, "id = ?",
                new String[]{String.valueOf(itemId)});
    }

    // ---------- Orders ----------

    /**
     * Places an order inside one database transaction:
     * checks block status, one-active-order rule and stock, then
     * reduces stock and saves the order. Returns the pickup code,
     * or an error message starting with "ERROR:".
     */
    public String placeOrder(long userId, String session, Map<Long, Integer> cart) {
        if (cart.isEmpty()) return "ERROR: Cart is empty";
        if (!isSessionOpenNow(session)) {
            return "ERROR: " + session + " ordering is closed (" +
                    sessionTimingText(session) + "). " + nextSessionText() + ".";
        }

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            User user = getUser(userId);
            if (user != null && user.blockedUntil > System.currentTimeMillis()) {
                String until = new SimpleDateFormat("dd MMM, hh:mm a", Locale.US)
                        .format(new Date(user.blockedUntil));
                return "ERROR: Ordering is blocked until " + until +
                        " because of no-show orders.";
            }

            Cursor active = db.rawQuery(
                    "SELECT COUNT(*) FROM orders WHERE user_id = ? AND status IN (?, ?)",
                    new String[]{String.valueOf(userId), STATUS_PENDING, STATUS_READY});
            int activeCount = active.moveToFirst() ? active.getInt(0) : 0;
            active.close();
            if (activeCount > 0) {
                return "ERROR: You already have an active order. " +
                        "Collect or cancel it before ordering again.";
            }

            double total = 0;
            for (Map.Entry<Long, Integer> e : cart.entrySet()) {
                Cursor c = db.rawQuery(
                        "SELECT name, price, stock FROM menu_items WHERE id = ?",
                        new String[]{String.valueOf(e.getKey())});
                if (!c.moveToFirst()) {
                    c.close();
                    return "ERROR: An item in your cart is no longer available.";
                }
                String name = c.getString(0);
                double price = c.getDouble(1);
                int stock = c.getInt(2);
                c.close();
                if (e.getValue() > stock) {
                    return "ERROR: Only " + stock + " portion(s) of " + name + " left.";
                }
                total += price * e.getValue();
            }

            String code = "A-" + (100 + new Random().nextInt(900));
            String now = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date());

            ContentValues ov = new ContentValues();
            ov.put("code", code);
            ov.put("user_id", userId);
            ov.put("session", session);
            ov.put("total", total);
            ov.put("status", STATUS_PENDING);
            ov.put("created_at", now);
            long orderId = db.insert("orders", null, ov);

            for (Map.Entry<Long, Integer> e : cart.entrySet()) {
                Cursor c = db.rawQuery(
                        "SELECT name, price FROM menu_items WHERE id = ?",
                        new String[]{String.valueOf(e.getKey())});
                c.moveToFirst();
                ContentValues iv = new ContentValues();
                iv.put("order_id", orderId);
                iv.put("item_id", e.getKey());
                iv.put("name", c.getString(0));
                iv.put("price", c.getDouble(1));
                iv.put("qty", e.getValue());
                db.insert("order_items", null, iv);
                c.close();

                db.execSQL("UPDATE menu_items SET stock = stock - ? WHERE id = ?",
                        new Object[]{e.getValue(), e.getKey()});
            }

            db.setTransactionSuccessful();
            return code;
        } finally {
            db.endTransaction();
        }
    }

    public List<Order> getOrdersForUser(long userId) {
        return queryOrders("WHERE o.user_id = ?", new String[]{String.valueOf(userId)});
    }

    public List<Order> getAllOrders() {
        return queryOrders("", null);
    }

    private List<Order> queryOrders(String where, String[] args) {
        List<Order> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT o.id, o.code, o.user_id, o.session, o.total, o.status, o.created_at, u.name " +
                        "FROM orders o JOIN users u ON u.id = o.user_id " + where +
                        " ORDER BY o.id DESC", args);
        while (c.moveToNext()) {
            Order o = new Order();
            o.id = c.getLong(0);
            o.code = c.getString(1);
            o.userId = c.getLong(2);
            o.session = c.getString(3);
            o.total = c.getDouble(4);
            o.status = c.getString(5);
            o.createdAt = c.getString(6);
            o.studentName = c.getString(7);
            o.itemsText = getOrderItemsText(o.id);
            list.add(o);
        }
        c.close();
        return list;
    }

    private String getOrderItemsText(long orderId) {
        StringBuilder sb = new StringBuilder();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT name, qty FROM order_items WHERE order_id = ?",
                new String[]{String.valueOf(orderId)});
        while (c.moveToNext()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(c.getString(0)).append(" x").append(c.getInt(1));
        }
        c.close();
        return sb.toString();
    }

    /** Items of one order (for student reorder). */
    public List<OrderItem> getOrderItems(long orderId) {
        List<OrderItem> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT item_id, name, price, qty FROM order_items WHERE order_id = ?",
                new String[]{String.valueOf(orderId)});
        while (c.moveToNext()) {
            OrderItem oi = new OrderItem();
            oi.itemId = c.getLong(0);
            oi.name = c.getString(1);
            oi.price = c.getDouble(2);
            oi.qty = c.getInt(3);
            list.add(oi);
        }
        c.close();
        return list;
    }

    public boolean hasActiveOrder(long userId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM orders WHERE user_id = ? AND status IN (?, ?)",
                new String[]{String.valueOf(userId), STATUS_PENDING, STATUS_READY});
        int n = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return n > 0;
    }

    /** How many Pending orders were placed before this one (queue position). */
    public int queueAhead(long orderId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM orders WHERE status = ? AND id < ?",
                new String[]{STATUS_PENDING, String.valueOf(orderId)});
        int n = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return n;
    }

    /** Kitchen prep summary: total quantity per item across Pending orders. */
    public List<ItemSale> prepSummary() {
        List<ItemSale> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT oi.name, SUM(oi.qty) FROM order_items oi " +
                        "JOIN orders o ON o.id = oi.order_id WHERE o.status = ? " +
                        "GROUP BY oi.name ORDER BY SUM(oi.qty) DESC, oi.name",
                new String[]{STATUS_PENDING});
        while (c.moveToNext()) {
            ItemSale s = new ItemSale();
            s.name = c.getString(0);
            s.qty = c.getInt(1);
            list.add(s);
        }
        c.close();
        return list;
    }

    public void updateOrderStatus(long orderId, String status) {
        ContentValues v = new ContentValues();
        v.put("status", status);
        getWritableDatabase().update("orders", v, "id = ?",
                new String[]{String.valueOf(orderId)});
    }

    /** Student cancels while Pending: quantity returns to stock. */
    public void cancelOrder(long orderId) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Cursor c = db.rawQuery(
                    "SELECT item_id, qty FROM order_items WHERE order_id = ?",
                    new String[]{String.valueOf(orderId)});
            while (c.moveToNext()) {
                db.execSQL("UPDATE menu_items SET stock = stock + ? WHERE id = ?",
                        new Object[]{c.getInt(1), c.getLong(0)});
            }
            c.close();
            ContentValues v = new ContentValues();
            v.put("status", STATUS_CANCELLED);
            db.update("orders", v, "id = ?", new String[]{String.valueOf(orderId)});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Manager marks a Ready order as no-show.
     * The food is already prepared, so stock is NOT returned
     * (it is counted as wastage in the report). The student gets
     * a strike: 2nd strike blocks ordering for 3 days,
     * 3rd and above blocks for 7 days.
     */
    public void markNoShow(long orderId, long userId) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues v = new ContentValues();
            v.put("status", STATUS_NOSHOW);
            db.update("orders", v, "id = ?", new String[]{String.valueOf(orderId)});

            User user = getUser(userId);
            int strikes = (user == null ? 0 : user.strikes) + 1;
            long blockedUntil = user == null ? 0 : user.blockedUntil;
            long day = 24L * 60L * 60L * 1000L;
            if (strikes == 2) blockedUntil = System.currentTimeMillis() + 3 * day;
            if (strikes >= 3) blockedUntil = System.currentTimeMillis() + 7 * day;

            ContentValues uv = new ContentValues();
            uv.put("strikes", strikes);
            uv.put("blocked_until", blockedUntil);
            db.update("users", uv, "id = ?", new String[]{String.valueOf(userId)});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    // ---------- Report ----------

    /**
     * Item-wise sales: quantity sold and revenue per item, counting
     * only "Collected and Paid" orders. This matches totalSales()
     * and salesForSession() above, which also count collected orders
     * with no date filter, so the item rows add up to the report
     * total. Name and price come from order_items (saved when the
     * order was placed), so renaming/repricing an item later does
     * not change past sales; sales under an old name stay as their
     * own row. Sorted by revenue, highest first.
     */
    public List<ItemSale> itemWiseSales() {
        List<ItemSale> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT oi.name, SUM(oi.qty), SUM(oi.qty * oi.price) " +
                        "FROM order_items oi JOIN orders o ON o.id = oi.order_id " +
                        "WHERE o.status = ? " +
                        "GROUP BY oi.name ORDER BY SUM(oi.qty * oi.price) DESC, oi.name",
                new String[]{STATUS_COLLECTED});
        while (c.moveToNext()) {
            ItemSale s = new ItemSale();
            s.name = c.getString(0);
            s.qty = c.getInt(1);
            s.revenue = c.getDouble(2);
            list.add(s);
        }
        c.close();
        return list;
    }

    public String dailyReport() {
        SQLiteDatabase db = getReadableDatabase();
        StringBuilder sb = new StringBuilder();

        Cursor total = db.rawQuery(
                "SELECT COUNT(*), COALESCE(SUM(total), 0) FROM orders WHERE status = ?",
                new String[]{STATUS_COLLECTED});
        if (total.moveToFirst()) {
            sb.append("Collected orders: ").append(total.getInt(0)).append("\n");
            sb.append("Total sales: Rs ").append(String.format(Locale.US, "%.0f", total.getDouble(1))).append("\n\n");
        }
        total.close();

        sb.append("Session-wise sales:\n");
        for (String session : SESSIONS) {
            Cursor c = db.rawQuery(
                    "SELECT COUNT(*), COALESCE(SUM(total), 0) FROM orders " +
                            "WHERE status = ? AND session = ?",
                    new String[]{STATUS_COLLECTED, session});
            if (c.moveToFirst()) {
                sb.append("  ").append(session).append(": ")
                        .append(c.getInt(0)).append(" orders, Rs ")
                        .append(String.format(Locale.US, "%.0f", c.getDouble(1))).append("\n");
            }
            c.close();
        }

        sb.append("\nItem-wise sales (collected & paid):\n");
        List<ItemSale> itemSales = itemWiseSales();
        if (itemSales.isEmpty()) {
            sb.append("  No collected orders yet\n");
        } else {
            for (ItemSale s : itemSales) {
                sb.append("  ").append(s.name).append(": x").append(s.qty)
                        .append(", Rs ")
                        .append(String.format(Locale.US, "%.0f", s.revenue)).append("\n");
            }
        }

        Cursor noShow = db.rawQuery(
                "SELECT COUNT(*) FROM orders WHERE status = ?", new String[]{STATUS_NOSHOW});
        if (noShow.moveToFirst()) {
            sb.append("\nNo-show orders (wastage): ").append(noShow.getInt(0)).append("\n");
        }
        noShow.close();

        sb.append("\nLeftover stock:\n");
        for (MenuItem m : getAllMenu()) {
            sb.append("  ").append(m.name).append(" (").append(m.session)
                    .append("): ").append(m.stock).append(" left\n");
        }
        return sb.toString();
    }
}
