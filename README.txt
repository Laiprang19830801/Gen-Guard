Gem Guard - ชุดไอคอนแอป
========================

วิธีติดตั้งในโปรเจกต์ Android Studio:

1. ก็อปทุกโฟลเดอร์ mipmap-* และ drawable/ ไปวางทับที่ app/src/main/res/
   (ถ้ามีไฟล์ ic_launcher.png เดิมอยู่แล้ว ให้ทับได้เลย)

2. ไฟล์ในโฟลเดอร์ store/ic_playstore_512.png
   ใช้ตอนอัปโหลดขึ้น Play Console ช่อง "App icon" (ต้องการพอดี 512x512)

3. ถ้าใช้ชื่อ ic_launcher ซ้ำกับไอคอนเดิมของ Gem AI อยู่แล้ว
   และไม่อยากให้ทับของเดิม ให้เปลี่ยนชื่อไฟล์ทั้งหมดเป็นอย่างอื่น เช่น
   ic_launcher_guard.png แล้วไปแก้ AndroidManifest.xml ของ Activity
   ที่เกี่ยวข้องกับฟีเจอร์ Guard ให้ชี้ไปที่ไอคอนใหม่แทน

4. Adaptive icon (Android 8+) จะโชว์เป็นโล่สมองบนพื้นหลังสีเข้ม #1D1D1F
   ส่วน legacy icon (Android รุ่นเก่ากว่า) จะเป็นภาพสี่เหลี่ยมเต็มพื้นหลังเดียวกัน
