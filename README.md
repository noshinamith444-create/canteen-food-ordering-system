# Canteen Food Ordering System

Mini Project-2 (BCPCP606), Department of Computer Applications,
MES College of Engineering, Kuttippuram.

Simple native Android app: **Java + XML layouts, no framework,
no external libraries.** Data is stored in SQLite on the phone
for this working prototype. For the final version, the database
layer (`DBHelper.java`) can be replaced with Firebase Authentication
+ Cloud Firestore as written in the proposal.

## How to run

1. Unzip this project.
2. Open the folder in Android Studio (File > Open).
3. Let Gradle sync finish.
4. Run on an emulator or a real phone (Run button).

## Demo accounts

- **Admin (Canteen Manager):** `admin@canteen` / `admin123`
- **Student:** tap "Register as Student" with any name, email and password.

Sample menu items for Breakfast, Lunch and Snacks are added
automatically the first time the app runs.

## Features

Student:
- Register and login
- Session-wise menu (Breakfast / Lunch / Snacks) with live stock
  count and Sold Out items
- Cart with maximum 2 portions per item
- Place order, get a pickup code (e.g. A-237), pay at counter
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

## Fake-booking protection (no online payment)

- Every order is tied to a registered student account and name.
- Only **one active order** per student at a time.
- Maximum **2 portions per item** per order.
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
- `app/src/main/java/com/mes/canteen/DBHelper.java` - SQLite database and all business logic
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
