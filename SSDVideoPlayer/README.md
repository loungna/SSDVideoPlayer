# SSD Video Player (Android TV)

แอพเล่นวิดีโอสำหรับกล่อง Android TV / TrueID TV ที่ออกแบบให้เปิดโฟลเดอร์จาก External SSD หรือแฟลชไดรฟ์โดยตรง ไม่พึ่งพา DocumentsUI ของระบบ และแก้ปัญหาซับไตเติลภาษาไทย `.srt`

## ฟีเจอร์หลัก
- สแกนไดรฟ์ USB / External SSD โดยตรง (`StorageManager` + mount paths `/storage`, `/mnt/media_rw`) ไม่เด้ง `Application not found` เมื่อกล่องตัด DocumentsUI
- รองรับปุ่มรีโมต D-Pad เต็มรูปแบบ (`Left`/`Right` กรอ 10 วินาที, `OK` เปิดแถบควบคุม, `Back` ย้อนกลับทีละโฟลเดอร์)
- ตรวจจับและแปลงรหัสไฟล์ `.srt` ภาษาไทยอัตโนมัติ (`UTF-8`, `UTF-16`, `Windows-874` / `TIS-620`) พร้อมปุ่มสลับรหัสและปรับดีเลย์ `-0.5s` / `+0.5s` และขนาดฟอนต์ขณะดู
- จำตำแหน่งที่ดูค้างไว้แยกตามไฟล์ และเรียงชื่อไฟล์แบบ Natural Sort (`EP2` มาก่อน `EP10`)
- มีไอคอนและแบนเนอร์สำหรับ `LEANBACK_LAUNCHER` (หน้าโฮม Android TV) และ `LAUNCHER`

## วิธี Build เป็นไฟล์ .apk

### วิธีที่ 1: ให้ GitHub Actions คอมไพล์ให้ (ไม่ต้องลง Android Studio)
1. แตกไฟล์ zip นี้ แล้วสร้าง Repository ใหม่บน GitHub (Private หรือ Public ก็ได้)
2. อัปโหลดไฟล์ทั้งหมดในโฟลเดอร์ขึ้นสาขา `main` (ตรวจให้แน่ใจว่ามีโฟลเดอร์ `.github/workflows/build-apk.yml`)
3. เปิดแท็บ **Actions** บน GitHub รอขั้นตอน **Build Android TV APK** ทำงานจนขึ้นเครื่องหมายถูกสีเขียว
4. กดเข้าไปดาวน์โหลด Artifact ชื่อ `SSDVideoPlayer-debug-apk` แล้วแตกไฟล์เพื่อนำ `app-debug.apk` ไปคัดลอกใส่ External SSD และติดตั้งบนกล่อง

### วิธีที่ 2: Build บนคอมพิวเตอร์ (Windows / MacBook Pro)
1. เปิด Android Studio แล้วเลือก **Open** โฟลเดอร์ `SSDVideoPlayer`
2. รอ Gradle Sync ดาวน์โหลด dependencies (JDK 17, Android SDK 34, Gradle 8.7)
3. กดเมนู **Build → Build Bundle(s) / APK(s) → Build APK(s)**
4. ไฟล์ `.apk` จะอยู่ที่ `app/build/outputs/apk/debug/app-debug.apk`

## วิธีติดตั้งบนกล่อง TrueID TV (ไม่ใช้ ADB)
1. คัดลอกไฟล์ `app-debug.apk` ลง External SSD แล้วเสียบเข้าช่อง USB ของกล่อง
2. เปิด **การตั้งค่า → แอป → การเข้าถึงแอปพิเศษ → ติดตั้งแอปที่ไม่รู้จัก** แล้วอนุญาตให้แอพจัดการไฟล์ (เช่น X-plore หรือ Cx File Explorer)
3. กดเลือกไฟล์ `app-debug.apk` เพื่อติดตั้ง
4. เปิดแอพครั้งแรก: หากกล่องเป็น Android 11 ขึ้นไป กดปุ่ม **อนุญาตสิทธิ์** ด้านบนเพื่อเปิด **เข้าถึงไฟล์ทั้งหมด (All files access)**

## ข้อจำกัดของฮาร์ดแวร์/เฟิร์มแวร์
- เสียงตระกูล DTS/TrueHD และ Codec ภาพที่ชิปกล่องไม่มีวงจรถอดรหัสฮาร์ดแวร์จะขึ้นอยู่กับเฟิร์มแวร์ของกล่องแต่ละรุ่น
- หาก External SSD ดึงไฟสูงเกินกำลังพอร์ต USB 2.0 ของกล่อง ให้ต่อผ่าน USB Hub ที่มีอะแดปเตอร์ไฟเลี้ยงแยก
