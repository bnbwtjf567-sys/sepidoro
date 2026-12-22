# Sepidoro 2.2 for Android (Android 5.0+ & Galaxy Tab 3)

نسخه بومی، سبک و کامل **Sepidoro** برای اندروید ۵٫۰ (API 21) به بالا و تبلت **Samsung Galaxy Tab 3** با قابلیت همگام‌سازی **گوگل درایو** و سازگاری ۱۰۰٪ با فرمت JSON نسخه مک و آیفون (`Sepidoro 2.2`).

## چرا این نسخه برای گلکسی تب ۳ و اندروید ۵ عالی کار می‌کند؟
- پیاده‌سازی سبک با Java و حداقل وابستگی (بدون Jetpack Compose سنگین)، مناسب برای سخت‌افزار و رم کم گلکسی تب ۳.
- **حداقل نسخه اندروید:** `minSdk 21` (Android 5.0 Lollipop).
- **عدم وابستگی به Google Play Services:** روی تبلت‌های قدیمی اندروید ۵ که Play Services آنها دیگر به‌روزرسانی نمی‌شود، همگام‌سازی گوگل درایو از طریق **REST API v3 + OAuth 2.0 (PKCE)** انجام می‌شود.
- **پشتیبانی دوگانه از همگام‌سازی:**
  1. **Google Drive REST API (OAuth 2.0):** مستقیم در مرورگر لاگین کنید و پوشه `Sepidoro` روی گوگل درایو ساخته/همگام می‌شود.
  2. **Storage Access Framework (SAF):** انتخاب مستقیم پوشه `Sepidoro` از فایل‌منیجر اندروید ۵ به بالا (پشتیبانی از گوگل درایو نصب‌شده، حافظه داخلی و سایر کلودها).
- **سازگاری کامل تاریخچه و تنظیمات با مک و آیفون:** زمان‌ها با استاندارد `Apple Reference Date (2001-01-01)` ذخیره می‌شوند و فایل‌های `sepidoro-<device>.json` مشترک هستند.
- **صدای پایان (`chime.wav`) و آیکون اصلی** مستقیماً از پروژه iOS منتقل شده‌اند.

## نحوه بیلد و نصب (APK) با Android Studio
1. **Android Studio** را باز کنید و گزینه **Open** را بزنید.
2. پوشه `Sepidoro-Android-2.2` را انتخاب کنید تا Gradle Sync انجام شود.
3. گلکسی تب ۳ را با کابل USB وصل کنید (با فعال‌سازی *USB Debugging*) یا از منوی **Build → Build Bundle(s) / APK(s) → Build APK(s)** فایل `.apk` بسازید.
4. فایل APK ساخته‌شده را روی گلکسی تب ۳ نصب کنید.

## راه‌اندازی Google Drive (OAuth 2.0 — بدون نیاز به Play Services)
1. وارد [Google Cloud Console](https://console.cloud.google.com/) شوید و یک پروژه بسازید.
2. **Google Drive API** را فعال (Enable) کنید.
3. در بخش **APIs & Services → Credentials** یک **OAuth 2.0 Client ID** از نوع **Android** یا **Desktop / Web** با Redirect URI زیر بسازید:
   ```
   com.sepidoro.app://oauth2redirect
   ```
4. مقدار **Client ID** را در تب **Settings** برنامه روی تبلت وارد کنید و دکمه **Connect Google Drive (OAuth)** را بزنید.
5. پس از اجازه دسترسی در مرورگر، برنامه به‌صورت خودکار به Sepidoro برمی‌گردد و پوشه `Sepidoro` را در گوگل درایو می‌سازد یا پیدا می‌کند.

> نکته: اگر اپلیکیشن گوگل درایو روی دستگاه فعال است و ترجیح می‌دهید از Cloud Console استفاده نکنید، می‌توانید از دکمه **Choose Sepidoro Folder (SAF)** استفاده کنید.
