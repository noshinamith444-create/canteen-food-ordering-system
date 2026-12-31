# Changelog

## v5.1 (current)
- Mock test-mode pay-first checkout (UPI / Card / Netbanking tabs,
  no real money): order is created only after payment succeeds.
- Payment status/method/id stored on the order; cancel while
  Pending shows a test refund; no-show has no refund.

## v5.0
- Firebase Authentication (Email/Password) for students,
  forgot-password by email, change password in Settings.
- Cloud Firestore sync across phones: menu, stock, orders,
  ordering override, favourites and strikes.
- Stock decrement protected against two phones ordering the
  last portion at the same time.
- Note: v5.0 and v5.1 are combined into one commit in this
  repository (the v4.0 -> v5.1 diff); v5.0 source was not kept
  separately, only its APK.

## v4.0
- Order status timeline, reorder, favourites, low-stock warnings,
  queue position, veg/non-veg filter.
- Manager: prep summary, pickup-code search, grouped orders.
- Button text-wrap fix for large-font phones.
- Data stored locally in SQLite (single phone).

## v3.x
- Edit item name/price, item-wise sales report.
- Collapsible "Add new item" form in manager screen.

## v2.x
- Zomato/Swiggy-style design, menu photos, search, cart bar.
- Automatic session timings (Breakfast 8:00-10:30,
  Lunch 12:30-14:30, Snacks 15:30-17:00) with manager override
  to open one session manually or close ordering.
- Per-piece pricing for snacks, exact stock entry.

## v1.0
- First working version: student ordering, manager stock and
  orders, pickup codes, one-active-order and quantity limits,
  no-show strikes/blocking, daily sales report (SQLite).
