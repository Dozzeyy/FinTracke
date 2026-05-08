# FinTrack - Count every penny

FinTrack is a robust, privacy-focused Android expense tracker designed to help you manage your finances with ease. It features automated transaction detection, biometric security, and a flexible budget management system.

## 🚀 Key Features

- **Automated SMS Detection:** Automatically parse transaction messages to save you time.
- **Multi Category:** In same Add transaction screen, pick more than one expense/ income categories to save your time by avoiding creation of multiple entries for the same shopping transaction.
- **Web App (Basic) :** Creates a local server to record transaction on any devices connected in your local network.
- **WebDAV Support:** Auto sync your database to any WebDAV supported cloud provider with optional E2EE support.
- **Biometric Security:** Secure your financial data with Fingerprint, Face ID, or System PIN.
- **Budgeting System:** Set targets for any category (Daily, Weekly, Monthly, Yearly) and track your progress in real-time.
- **Advanced Tags:** Organize transactions with multi-select tags for deep analytical insights.
- **Integrated Calculator:** Perform quick calculations directly within the amount field.
- **Global Search:** Search through all transaction notes, accounts, categories, and tags instantly.
- **Dual Number Systems:** Toggle between **Lakhs/Crores** (Indian) and **Millions/Billions** (International) formatting.
- **Database Management:** 
    - Full manual and scheduled backups.
    - Export transactions to CSV/Excel.
    - Seamlessly import existing database files.

[Download latest version of APK 1.1.81](https://t.me/openapps_FOSS)

To verify the downloaded APK use this SHA256 fingerprint of the signing certificate - `01:B4:4F:52:93:6A:32:FD:70:33:E2:15:15:AA:59:57:77:6C:4B:EC:22:4B:1D:17:0A:B0:8A:CA:5A:61:6E:38`


Check App screenshots here
<div style="display: flex; justify-content: center; gap: 10px; flex-wrap: wrap;">
  <img src="https://github.com/Dozzeyy/FinTrack/tree/main/fastlane/metadata/android/en-US/images/phoneScreenshots/1.png?raw=true" alt="Screen 1" width="200">
  <img src="https://github.com/Dozzeyy/FinTrack/tree/main/fastlane/metadata/android/en-US/images/phoneScreenshots/2.png?raw=true" alt="Screen 2" width="200">
  <img src="https://github.com/Dozzeyy/FinTrack/tree/main/fastlane/metadata/android/en-US/images/phoneScreenshots/3.png?raw=true" alt="Screen 3" width="200">
  <img src="https://github.com/Dozzeyy/FinTrack/tree/main/fastlane/metadata/android/en-US/images/phoneScreenshots/4.png?raw=true" alt="Screen 4" width="200">
</div>

<div style="display: flex; justify-content: center; gap: 10px; flex-wrap: wrap;">
  <img src="https://github.com/Dozzeyy/FinTrack/tree/main/fastlane/metadata/android/en-US/images/phoneScreenshots/5.png?raw=true" alt="Screen 1" width="200">
  <img src="https://github.com/Dozzeyy/FinTrack/tree/main/fastlane/metadata/android/en-US/images/phoneScreenshots/6.png?raw=true" alt="Screen 2" width="200">
</div>

## 🛠 Tech Stack

- **Language:** Kotlin
- **UI Framework:** Jetpack Compose
- **Database:** Room (SQLite with TRUNCATE journal mode for data integrity)
- **Background Tasks:** WorkManager (for scheduled backups)
- **Security:** Android Biometric API

## 📂 Project Structure

- `app/src/main/kotlin/com/openapps/fintrack/data`: Data entities, DAO, and database configuration.
- `app/src/main/kotlin/com/openapps/fintrack/ui`: Composable screens and ViewModel logic.
- `app/src/main/kotlin/com/openapps/fintrack/ui/theme`: App-wide theme configuration (Light, Dark, OLED Dark).

## 📄 License

This project is open-source. You are free to contribute. For inquiries, contact: app.upstream242@passmail.com

---
*Built with ❤️ to help you take control of your financial journey.*
