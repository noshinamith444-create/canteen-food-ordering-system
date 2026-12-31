# Canteen Food Ordering System

Mini Project-2 (BCPCP606), Department of Computer Applications,
MES College of Engineering, Kuttippuram.

Simple native Android app: **Java + XML layouts, no framework,
no external libraries.** Since v5.0 data lives in **Firebase**
(Authentication Email/Password + Cloud Firestore), so menu, stock
and orders sync across phones. Firebase is called through its REST
APIs with `HttpURLConnection` + `org.json` (both built into
Android) - no Firebase SDK - see `Firebase.java`.

## Screenshots

| Login | Student menu | Orders & pickup code |
|---|---|---|
| ![Login](screenshots/01-login.jpg) | ![Student menu](screenshots/02-student-menu.jpg) | ![Orders](screenshots/03-orders-pickup-code.jpg) |

| Manager orders | Manager: add item |
|---|---|
| ![Manager orders](screenshots/04-manager-orders.jpg) | ![Add item](screenshots/05-manager-add-item.jpg) |

## How to run

1. Unzip this project.
2. Open the folder in Android Studio (File > Open).
3. Let Gradle sync finish.
4. Run on an emulator or a real phone (Run button).

## Demo accounts

- **Admin (Canteen Manager):** `admin@canteen` / `admin123`
- **Student:** register with name, email and a password of 6+
  characters (Firebase Authentication), then login and order
  right away. "Forgot password?" sends a reset email. Old v4.0
  local accounts do not carry over - register fresh in v5.0.

Sample menu items for Breakfast, Lunch and Snacks are seeded into
Firestore automatically the first time the app opens with an empty
menu.

## Features

Student:
- Register and login
- Session-wise menu (Breakfast / Lunch / Snacks) with live stock
  count and Sold Out items
- Cart with maximum 4 portions per item
- Pay first through the test checkout (no real money), then
  get a pickup code (e.g. A-237); nothing to pay at the counter
- Track order status: Pending -> Ready -> Collected and Paid
- Cancel order while it is still Pending (stock returns)

Admin (Canteen Manager):
- Add menu items with price, session and daily stock
- Edit an existing item's name and price (Edit button; session,
  stock and photo stay the same, past orders keep their old
  name/price)
- Increase / decrease stock, or mark an item Sold Out
- View all orders with student name, items, total and pickup code
- Mark orders Ready, then Collected and Paid, or No-show
- Daily report: collected orders, total sales, session-wise sales,
  item-wise sales (quantity sold and revenue per item, Collected
  and Paid orders only), no-show wastage and leftover stock

## Fake-booking protection

- Every order is tied to a registered student account and name.
- Only **one active order** per student at a time.
- Maximum **4 portions per item** per order.
- Free cancel only while Pending, not after Ready.
- **No-show strikes:** manager marks a Ready order as No-show.
  1st strike = warning, 2nd strike = ordering blocked 3 days,
  3rd strike = blocked 7 days.
- No-show food is counted as wastage in the report, not returned
  to stock, because it was already prepared.
- Pickup code must be shown at the counter, so nobody can collect
  another student's food.

## Project structure

- `app/src/main/java/com/mes/canteen/MainActivity.java` - login / register
- `app/src/main/java/com/mes/canteen/StudentActivity.java` - student screens
- `app/src/main/java/com/mes/canteen/AdminActivity.java` - manager screens
- `app/src/main/java/com/mes/canteen/DBHelper.java` - cloud data layer + business logic
- `app/src/main/java/com/mes/canteen/Firebase.java` - Firebase Auth/Firestore REST calls
- `app/google-services.json` - Firebase project config (canteen-food-ordering)
- `app/src/main/res/layout/` - XML screen layouts

## Team

- Mehana C P (MES24BCA012)
- Aflah C (MES24BCA003)
- Noshin Amith A (MES24BCA027)
- Fathima Minha V P (MES24BCA009)

Guide: Priya JD

## Version 2.0 (design update)
- Zomato/Swiggy-style design: gradient header, menu cards with food photos,
  session chips (Breakfast/Lunch/Snacks), search, ADD + quantity stepper,
  sticky green cart bar, status pills and pickup-code order cards.
- Admin can add a photo for each menu item from the gallery
  (Add item -> Choose photo), or change a photo later (Photo button).
  Items without a photo show a colourful emoji placeholder.
- Admin tabs: Menu / Orders / Report with sales stat boxes.
- Session auto-selects by time of day. App icon added.
- Database upgraded to v2 (image_path, emoji) without deleting old data.

## Version 3.0
- Admin can edit an existing menu item's name and price
  (Menu tab -> Edit). Session, stock and photo are unchanged,
  and orders already placed keep their saved name/price.
- Report tab now shows item-wise sales: quantity sold and
  revenue per item, counting Collected and Paid orders only
  (same rule as the total/session sales, so rows add up to
  the total). Sorted by revenue, highest first.

## Version 5.0 (Firebase)
- Students register/login with Firebase Authentication; profile,
  strikes, block status and favourites live in Firestore `users/{uid}`.
- Menu, stock, orders and the manager ordering override live in
  Firestore (`menu_items`, `orders`, `settings/ordering`) and refresh
  every few seconds, so student and manager phones stay in sync.
- Forgot password (reset email) and change password in Settings.
- Menu photos are compressed (max ~400px JPEG) and stored base64 in
  the menu document, so they appear on every phone.
- Stock changes use Firestore `updateTime` preconditions with retry,
  so two students cannot oversell the last portion.
- Daily report counts today's orders.
- **Security warning:** Firestore is currently in **test mode**
  (open rules) for development/demo. Before any real use, lock the
  rules down (authenticated students can read menu/create own orders;
  only manager can edit menu/orders) and give the manager a real
  Firebase account instead of the local demo login.

## Version 5.1 (test-mode payment, pay-first)
- Checkout is now **pay-first**: cart -> Pay -> test checkout ->
  order is created only after payment succeeds. If order creation
  fails after payment (e.g. stock just ran out), the student sees
  "Refund initiated (test)" instead of a silent paid-without-order.
- The checkout is a **mock gateway in TEST MODE: no real money**
  moves, nobody is charged and nobody receives anything. It is
  styled like a real gateway with UPI / Card / Netbanking options,
  a processing state, success/failure screens and a fake
  transaction ID (`pay_test_...`) stored on the order
  (`paymentStatus`, `paymentMethod`, `paymentId`, `paidAt`).
- **Test credentials:**
  - UPI `success@oktest` = paid; `failure@oktest` = payment failed
    (cart kept, no order placed).
  - Card `4111 1111 1111 1111`, any future expiry, any 3-digit CVV
    = paid; any card ending `0002` (e.g. `4000 0000 0000 0002`)
    = declined.
  - Netbanking: pick SBI / HDFC / ICICI / Axis / Federal = paid.
- Manager order cards show a **Paid ✓ (Test)** badge with method
  and transaction ID; the report counts today's paid (test) orders.
  Collected sales meaning is unchanged.
- Cancel while Pending = stock returns + **Refunded (Test)**.
  No-show after Ready = strike, no refund. Reorder also pays first.
- Viva line: *"Payment is integrated in test mode; switching to a
  live gateway like Razorpay only needs production keys."* Going
  live for real would additionally need server-side payment
  verification (e.g. Firebase Cloud Functions) and locked-down
  Firestore rules - never verify payments only inside the app.

