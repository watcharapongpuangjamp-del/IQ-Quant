# คู่มือการใช้งานระบบ IQ Quant — AI Trading Terminal (ฉบับสมบูรณ์)

**IQ Quant** คือแพลตฟอร์มการวิเคราะห์เชิงปริมาณและการเทรดแบบไฮบริดสำหรับตลาด **IQ Option Binary & OTC 24/7** ประกอบด้วยแอปพลิเคชัน Android (Jetpack Compose) และเครื่องยนต์วิเคราะห์ฝั่งเซิร์ฟเวอร์ (Python FastAPI + SQLite WAL + Broker Bridge)

> **คำเตือนสำคัญด้านความเสี่ยง:** ระบบทำงานภายใต้หลักการ **Capital Preservation & Fail-Closed** โดยค่าเริ่มต้นคือบัญชี **PRACTICE** เสมอ และจะไม่อนุญาตให้ส่งคำสั่งจริง (**REAL**) จนกว่าจะผ่านเกณฑ์ความปลอดภัยครบทั้ง 5 ข้อและการยืนยันจากผู้ใช้โดยตรง

---

## สารบัญ
1. [ภาพรวมสถาปัตยกรรมและหลักการทำงาน](#1-ภาพรวมสถาปัตยกรรมและหลักการทำงาน)
2. [การติดตั้งและเริ่มต้นใช้งาน Python FastAPI Server](#2-การติดตั้งและเริ่มต้นใช้งาน-python-fastapi-server)
3. [การเชื่อมต่อแอป Android เข้ากับเซิร์ฟเวอร์ (Keystore Vault)](#3-การเชื่อมต่อแอป-android-เข้ากับเซิร์ฟเวอร์-keystore-vault)
4. [การลงชื่อเข้าใช้บัญชี IQ Option (2FA และ Biometric Unlock)](#4-การลงชื่อเข้าใช้บัญชี-iq-option-2fa-และ-biometric-unlock)
5. [คู่มือการใช้งานทั้ง 5 แท็บหลัก](#5-คู่มือการใช้งานทั้ง-5-แท็บหลัก)
   - [5.1 แท็บ Terminal (กราฟ สัญญาณ AI และส่งคำสั่ง 11 ขั้นตอน)](#51-แท็บ-terminal)
   - [5.2 แท็บ Backtest (ระบบสแกนคู่เงิน OTC 24/7 และ Walk-Forward Backtest)](#52-แท็บ-backtest)
   - [5.3 แท็บ Strategy (กลยุทธ์ 8 โมดูล และ ML Calibration)](#53-แท็บ-strategy)
   - [5.4 แท็บ Risk (เกราะป้องกันความเสี่ยง Emergency Stop และโหมด REAL)](#54-แท็บ-risk)
   - [5.5 แท็บ Hub (IQ Option Auth, Server Vault, Telegram, GitHub และ Trade Journal)](#55-แท็บ-hub)
6. [การจัดการสถานะออเดอร์และ Broker Reconciliation](#6-การจัดการสถานะออเดอร์และ-broker-reconciliation)
7. [ความปลอดภัยของข้อมูล (Security & Privacy)](#7-ความปลอดภัยของข้อมูล-security--privacy)
8. [รายการ API Endpoints และ WebSocket Channels](#8-รายการ-api-endpoints-และ-websocket-channels)
9. [การแก้ไขปัญหาที่พบบ่อย (Troubleshooting)](#9-การแก้ไขปัญหาที่พบบ่อย-troubleshooting)
10. [การรันชุดทดสอบ (Testing & CI)](#10-การรันชุดทดสอบ-testing--ci)

---

## 1. ภาพรวมสถาปัตยกรรมและหลักการทำงาน

ระบบแบ่งออกเป็น 2 ส่วนที่ทำงานร่วมกันแบบเรียลไทม์:

1. **Android Terminal (Kotlin + Jetpack Compose + Room + Android Keystore)**
   - แสดงผลกราฟแท่งเทียน สัญญาณ AI แถบสถานะ WebSocket 4 ช่องทาง และประวัติการเทรด
   - จัดเก็บประวัติออเดอร์ แท่งเทียน ผล Backtest และ Audit Log ลงใน **Room Database** บนเครื่อง (แยกข้อมูล `PRACTICE` และ `REAL` ออกจากกันชัดเจน)
   - เข้ารหัส API Token, GitHub PAT, Telegram Bot Token ด้วย **AndroidKeyStore AES-256-GCM** (`KeystoreVault`)
   - เข้ารหัส Session Token ของ IQ Option ด้วย **EncryptedSharedPreferences (AES256-SIV / AES256-GCM)** พร้อมปลดล็อกด้วยลายนิ้วมือ/ใบหน้า (`BiometricPrompt`)

2. **Python FastAPI Hybrid Engine + SQLite WAL (`python_engine/`)**
   - วิเคราะห์อินดิเคเตอร์จากแท่งเทียนที่ปิดแล้ว (**Closed Candle Only**) เพื่อป้องกัน Look-Ahead Bias
   - ประเมินสภาวะตลาด (**Market Regime Detection**), คัดเลือกกลยุทธ์, คำนวณ Calibration Probability ด้วย ML, และสแกนคู่เงิน OTC ตามช่วงเวลา ICT
   - ตรวจสอบทุกคำสั่งด้วย **Independent Fail-Closed Risk Engine** ก่อนส่งต่อไปยัง **Execution Pipeline 11 ขั้นตอน**
   - บันทึกออเดอร์ คีย์กันส่งซ้ำ (`idempotency_key`) ค่า Risk State กลยุทธ์ และ ML Registry ลงใน **SQLite (WAL Mode)** เพื่อไม่ให้ข้อมูลสูญหายเมื่อรีสตาร์ตเซิร์ฟเวอร์

### โครงสร้าง 11-Stage Execution Pipeline
ทุกคำสั่งเทรดต้องผ่านลำดับขั้นต่อไปนี้โดย **ไม่สามารถข้าม Risk Gate ได้**:
1. `DATA` — ดึงข้อมูลแท่งเทียนจากฟีดตลาด
2. `VALIDATE` — ตรวจสอบความสมบูรณ์ของข้อมูล (แท่งเทียนขาด, เวลาซ้ำ, ข้อมูลล่าช้า)
3. `ANALYZE` — คำนวณอินดิเคเตอร์และสภาวะตลาด (ใช้แท่งปิดสมบูรณ์)
4. `SIGNAL` — สร้างการตัดสินใจ `CALL` / `PUT` / `NO_TRADE` พร้อมเหตุผลสนับสนุน/คัดค้าน
5. `STRATEGY` — จับคู่กลยุทธ์ที่เหมาะสมกับสภาวะตลาดปัจจุบัน
6. `RISK_GATE` — ตรวจขีดจำกัดความเสี่ยงอิสระ (Fail-Closed)
7. `AUTHORIZE` — ตรวจสิทธิ์ `PRACTICE` หรือ `REAL` (ต้องมีการยืนยันชัดเจนในโหมด REAL)
8. `SUBMIT` — ส่งคำสั่งไปยัง Practice Ledger หรือ IQ Option Bridge (`REAL`)
9. `SETTLE` — ปิดผลกำไร/ขาดทุน (โหมด REAL รอผลจาก Broker/Reconciliation เท่านั้น ไม่จำลองผลล่วงหน้า)
10. `LOG` — บันทึกลง SQLite และ Room Database
11. `NOTIFY_SYNC` — กระจายสถานะผ่าน `/ws/trading` และส่งแจ้งเตือน Telegram (หากเปิดใช้งาน)

---

## 2. การติดตั้งและเริ่มต้นใช้งาน Python FastAPI Server

### ข้อกำหนดเบื้องต้น
- Python **3.11+**
- ไฟล์แพ็กเกจใน `python_engine/requirements.txt`

### ขั้นตอนการติดตั้งและตั้งค่าตัวแปรสภาพแวดล้อม
```bash
cd python_engine
pip install -r requirements.txt
```

กำหนดค่า Environment Variables (แทนที่ค่าตัวอย่างด้วย Token/URL จริงของคุณ อย่าบันทึกค่าจริงลง Git):
```bash
# บังคับตรวจ Bearer Token ทั้ง REST API และ WebSocket (แนะนำอย่างยิ่ง)
export IQ_QUANT_API_TOKEN="<ตั้งรหัส_Bearer_Token_ที่ปลอดภัยของคุณ>"

# เส้นทางไฟล์ SQLite WAL (ค่าเริ่มต้น: python_engine/data/iq_quant.db)
export IQ_QUANT_DB_PATH="./data/iq_quant.db"

# URL ของ IQ Option Bridge Sidecar สำหรับล็อกอินจริงและส่งคำสั่ง REAL (ต้องเป็น HTTPS หรือ localhost)
export IQ_OPTION_BRIDGE_URL="https://your-iq-bridge.example.com"

# จำกัดจำนวน Request ต่อนาที (ค่าเริ่มต้น: 180)
export IQ_QUANT_RATE_LIMIT_RPM="180"
```

### คำสั่งรันเซิร์ฟเวอร์
```bash
cd python_engine
uvicorn app.main:app --host 0.0.0.0 --port 8000
```
ตรวจสอบการทำงานเบื้องต้นโดยเปิดเบราว์เซอร์หรือ `curl`:
```bash
curl http://127.0.0.1:8000/health
```
ผลลัพธ์ควรแสดง `"status": "ok"` พร้อมข้อมูล `"auth_enabled"`, `"risk_emergency_stop"` และ `"real_mode_verified"`

---

## 3. การเชื่อมต่อแอป Android เข้ากับเซิร์ฟเวอร์ (Keystore Vault)

1. เปิดแอป **IQ Quant** -> กดแท็บ **Hub** (มุมขวาล่าง) หรือกดปุ่ม **"ตั้งค่า & เชื่อมต่อ Python FastAPI Server"** บนหน้า Terminal เมื่อยังไม่เชื่อมต่อ
2. เลื่อนไปที่การ์ด **Custom Python FastAPI Server & Vault**
3. กรอกข้อมูล:
   - **FastAPI Server URL**:
     - หากใช้ Android Emulator บนเครื่องเดียวกับ FastAPI Server ให้ใช้ `http://10.0.2.2:8000`
     - หากใช้มือถือจริงเชื่อมต่อเซิร์ฟเวอร์ภายนอก ให้ใช้ `https://...` เท่านั้น (เพื่อความปลอดภัยผ่าน TLS)
   - **API Bearer Token**: กรอก Token เดียวกับ `IQ_QUANT_API_TOKEN` ที่ตั้งไว้บนเซิร์ฟเวอร์ (แอปจะเข้ารหัสด้วย AES-256-GCM และแสดงเฉพาะอักขระหัว-ท้ายเมื่อบันทึกแล้ว)
   - **IQ Option Bridge Account Label** *(ไม่บังคับ)*: ชื่อป้ายกำกับสำหรับจำบัญชี
4. กดปุ่ม **"บันทึก Keystore AES และเชื่อมต่อเซิร์ฟเวอร์"**
5. เมื่อเชื่อมต่อสำเร็จ:
   - จุดสถานะมุมซ้ายบนของ Top Bar จะเปลี่ยนเป็น **สีเขียว** พร้อมแสดงยอดคงเหลือ
   - แถบ WebSocket ในแท็บ Terminal จะเปลี่ยนเป็น `ON`

---

## 4. การลงชื่อเข้าใช้บัญชี IQ Option (2FA และ Biometric Unlock)

ระบบรองรับการลงชื่อเข้าใช้ผ่าน **FastAPI Bridge** เพื่อความปลอดภัย ไม่ส่งรหัสผ่านตรงจากมือถือไปยัง API ภายนอกที่ไม่ได้ตรวจสอบ และ **ไม่บันทึกรหัสผ่านลงในตัวเครื่อง**

### ขั้นตอนการล็อกอินด้วย Email / Password + 2FA
1. ตรวจสอบว่า `IQ_OPTION_BRIDGE_URL` ถูกตั้งค่าไว้บน Python FastAPI Server แล้ว (หากยังไม่ได้ตั้งค่า สถานะจะขึ้น `BRIDGE_UNCONFIGURED`)
2. ไปที่แท็บ **Hub** -> การ์ด **IQ Option Account Sign-In** (หรือกดปุ่มลัด **IQ: OFFLINE** ที่มุมขวาบนของแถบ Top Bar)
3. กรอก **IQ Option Email** และ **IQ Option Password** แล้วกด **"ลงชื่อเข้าใช้ IQ Option"**
   - *หมายเหตุ:* แอปจะล้างช่อง Password ออกจากหน่วยความจำทันทีหลังกดส่ง
4. หากบัญชีเปิด **2FA (Two-Factor Authentication)** ระบบจะเปลี่ยนสถานะเป็น `AWAITING_2FA` และแสดงช่อง **รหัส OTP 2FA (6 หลัก)**:
   - กรอกรหัส OTP แล้วกด **"ยืนยันรหัส 2FA"**
5. เมื่อสำเร็จ สถานะจะเปลี่ยนเป็น `VERIFIED` พร้อมแสดงยอด **PRACTICE Balance** และ **REAL Balance** และปุ่มลัดด้านบนจะเปลี่ยนเป็น **`IQ: VERIFIED`**

### การเปิดใช้งาน Biometric Unlock (กู้คืน Session โดยไม่ต้องกรอกรหัสผ่าน)
1. ในการ์ด **IQ Option Account Sign-In** เปิดสวิตช์ **"Biometric Unlock (EncryptedSharedPreferences)"**
2. แอปจะจัดเก็บเฉพาะ `Email` + `Session Token` ในพื้นที่เข้ารหัส (ไม่เก็บรหัสผ่าน)
3. ในครั้งถัดไปที่เปิดแอปหรือ Session ฝั่งเซิร์ฟเวอร์ถูกรีเซ็ต ปุ่มลัดด้านบนจะแสดง **`IQ: LOCKED`** และในการ์ดจะมีปุ่ม **"ปลดล็อก Session ด้วย Biometrics"** ให้สแกนลายนิ้วมือหรือใบหน้าเพื่อกู้คืน Session กับ Bridge โดยอัตโนมัติ

---

## 5. คู่มือการใช้งานทั้ง 5 แท็บหลัก

### 5.1 แท็บ Terminal
หน้าหลักสำหรับติดตามตลาด วิเคราะห์สัญญาณ AI และส่งคำสั่งเทรด
- **แบนเนอร์ Best OTC Pick**: แสดงคู่เงิน OTC อันดับ 1 จากการสแกนล่าสุด พร้อมปุ่ม **"ดูอันดับ OTC"** และ **"สลับไปคู่เงินนี้"**
- **แถบเลือกสินทรัพย์และกรอบเวลา (Asset & Timeframe)**:
  - รองรับคู่เงิน OTC 24/7 (`EURUSD-OTC`, `GBPUSD-OTC`, `USDJPY-OTC`, `AUDUSD-OTC`, `EURJPY-OTC`, `BTCUSD-OTC`, `ETHUSD-OTC`) และตลาดปกติ (`EURUSD`, `GBPUSD`, `XAUUSD`)
  - Timeframe: `1m`, `2m`, `5m`, `15m`, `1h`
- **แถบสถานะ WebSocket 4 ช่องทาง (`ws_status_strip`)**:
  - `MKT` (`/ws/market`) — อัปเดตแท่งเทียนล่าสุดแบบเรียลไทม์ทุก 2 วินาที
  - `SIG` (`/ws/signals`) — สตรีมสัญญาณ AI ล่าสุดทุก 5 วินาที
  - `TRD` (`/ws/trading`) — ซิงก์สถานะออเดอร์จาก SQLite เข้า Room อัตโนมัติทุก 3 วินาที
  - `SYS` (`/ws/system`) — ตรวจสอบ Emergency Stop, ยอดเงิน PRACTICE/REAL และสถานะ Broker ทุก 4 วินาที
  - *หากการเชื่อมต่อหลุด ระบบจะ Reconnect อัตโนมัติแบบ Exponential Backoff (2s → 4s → 8s → 16s → 30s)*
- **AI Signal Intelligence**:
  - แสดงการตัดสินใจ `CALL` / `PUT` / `NO_TRADE` พร้อมชื่อกลยุทธ์และเวอร์ชันโมเดล
  - แยกแสดงค่า **Probability (Calibrated)** (ความน่าจะเป็นหลังปรับเทียบจากสถิติย้อนหลัง) และ **Evidence Confidence** (คุณภาพและความสอดคล้องของหลักฐาน)
  - แสดงรายการ **เหตุผลสนับสนุน (Supporting Evidence)** และ **ปัจจัยคัดค้าน (Contradicting Evidence)**
- **อินดิเคเตอร์เชิงปริมาณ (Closed Candle Confirmed)**:
  - แสดงค่า RSI (14), ADX (14), Stoch %K, EMA 9/21/50, MACD Hist, ATR Vol % และ VWAP (สำหรับตลาดที่มี Volume น่าเชื่อถือ)
- **แถบส่งคำสั่งผ่าน Risk Gate**:
  - เลือกจำนวนเงินเดิมพัน (`$5`, `$10`, `$25`, `$50`) และกด **"รัน 11-Stage Order"**

### 5.2 แท็บ Backtest
ศูนย์กลางสแกนตลาด OTC 24/7 และทดสอบกลยุทธ์ย้อนหลัง
- **ระบบสแกนและแนะนำสินทรัพย์ OTC 24/7**:
  - วิเคราะห์ช่วงเวลาปัจจุบันอัตโนมัติตาม **ICT Session (UTC+7)**
  - เลือกตัวกรอง **"OTC 24/7 เท่านั้น"** หรือ **"รวม Binary"**
  - กดปุ่มรีเฟรชเพื่อสแกนใน TF ปัจจุบัน หรือกด **"สแกนทุก TF (1m–15m) เพื่อหาคู่เงินที่ดีที่สุด"** เพื่อเปรียบเทียบข้ามหลาย Timeframe
  - แสดงอันดับตามคะแนนความสมดุล (**ความผันผวน ATR% / Wick Noise + สถิติย้อนหลัง Walk-Forward + Payout %**) พร้อมป้าย `Volatility Zone`:
    - `OPTIMAL` — ความผันผวนเหมาะสมและไส้เทียนรบกวนต่ำ
    - `MODERATE` — ความผันผวนปานกลาง
    - `LOW_SQUEEZE` — ตลาดบีบตัวแคบ
    - `HIGH_RISK` — สวิงแรง/ไส้เทียนยาว ควรระวัง
  - กดขยายการ์ดเพื่อดู `ATR%`, `Session WR`, `PF`, `Wick/Body` และกด **"ส่งเข้า Backtest"** หรือ **"เปิดใน Terminal"** ด้วยตนเอง
- **Walk-Forward Backtest Runner**:
  - เลือกสินทรัพย์ กลยุทธ์ Timeframe (`1m`, `2m`, `5m`, `15m`) และจำนวนแท่ง (`180`, `300`, `500 Bars`) แล้วกด **"รัน Backtest"**
  - แสดงกราฟ Equity Curve, Win Rate, OOS Win Rate, Net P&L, Profit Factor, Max Drawdown และบันทึกผลไว้ใน Room อัตโนมัติ

### 5.3 แท็บ Strategy
จัดการกลยุทธ์และวงจรโมเดล Machine Learning
- **ML Adaptive Learning & Calibration**:
  - แสดงข้อมูลโมเดลปัจจุบัน, OOS Accuracy, Brier Score และ Model Drift
  - กด **"Train Walk-Forward"** เพื่อเทรนโมเดลใหม่ด้วย Chronological Split (Zero-Leakage) + Platt Calibration
  - กด **"Rollback"** เพื่อย้อนกลับไปใช้โมเดลเวอร์ชันที่ผ่านการตรวจรับรองก่อนหน้าหากพบ Model Drift
- **8 Modular Strategies** (เปิด/ปิดแยกแต่ละโมดูลได้ทันทีและบันทึกลง SQLite):
  1. `EMA Trend Following`
  2. `RSI Reversal`
  3. `MACD Momentum`
  4. `Bollinger Band Mean Reversion`
  5. `Breakout Detection`
  6. `Volatility-Adaptive Strategy`
  7. `Multi-Timeframe Confirmation`
  8. `Market Regime Adaptive Strategy`

### 5.4 แท็บ Risk
ศูนย์ควบคุมความเสี่ยงอิสระ (AI ไม่สามารถข้ามหรือแก้ไขค่าได้)
- **Emergency Stop**: กด **"EMERGENCY STOP — หยุดเทรดฉุกเฉินทันที"** เพื่อบล็อกคำสั่งใหม่ทั้งหมดและบังคับระบบกลับสู่โหมด Fail-Closed/PRACTICE
- **การสลับบัญชี (`PRACTICE` / `REAL`)**:
  - โหมด `PRACTICE` เป็นค่าเริ่มต้นเสมอ
  - การสลับเข้าสู่ **`REAL`** ต้องกดผ่าน **AlertDialog ยืนยัน** และผ่านเงื่อนไขทั้ง 4+1 ข้อ ได้แก่:
    1. FastAPI Server เชื่อมต่อแล้ว
    2. Broker Session สำหรับ REAL ยืนยันแล้ว (`VERIFIED`)
    3. เปิดสิทธิ์ `allow_real_trading` ใน Risk Config แล้ว
    4. Emergency Stop ปิดอยู่
    5. ผู้ใช้กดปุ่ม **"ยืนยันเปิด REAL"** ใน Dialog ด้วยตนเอง
- **Risk Limits Configuration**: ตั้งค่า `Max Risk/Trade %`, `Max Daily Loss %`, `Max Drawdown %`, `Min Prob %`, สวิตช์ `อนุญาตสินทรัพย์ OTC 24/7`, และสวิตช์ `ปลดล็อกสิทธิ์เทรด REAL` แล้วกด **"บันทึกค่า Risk Guard"**
- **11-Stage Execution Trace**: แสดงรายละเอียดทุกขั้นตอนของออเดอร์ล่าสุดว่าผ่านหรือถูกบล็อกที่ด่านใด

### 5.5 แท็บ Hub
รวมการตั้งค่า การเชื่อมต่อ บริการเสริม และบันทึกการเทรด
- **IQ Option Account Sign-In**: ล็อกอิน Email/Password + 2FA + Biometric Unlock (ตามรายละเอียดใน [หัวข้อ 4](#4-การลงชื่อเข้าใช้บัญชี-iq-option-2fa-และ-biometric-unlock))
- **Daily P&L & Performance Analytics**: สลับดูสถิติระหว่าง **`PRACTICE Mode`** และ **`REAL Mode`** แยกจากกันชัดเจน
- **Custom Python FastAPI Server & Vault**: ตั้งค่า URL และ Bearer Token ของ FastAPI
- **GitHub Storage & Actions Workflows**: กรอก GitHub Owner, Repo Name, Branch, Personal Access Token (PAT) เพื่อส่งออก **`Export Journal`**, **`Export Backtest`**, หรือ **`Push .github/workflows/iq_quant_backtest.yml`**
- **Telegram Trade & Risk Alerts**: ใส่ Bot Token + Chat ID, เปิด/ปิดการแจ้งเตือน, และกด **"ทดสอบส่ง Alert"** (ระบบจะส่งแจ้งเตือนเมื่อส่งออเดอร์สำเร็จ/ถูกบล็อก ล็อกอิน IQ Option หรือเปิด Emergency Stop)
- **Trade Journal (Room Local)**: แสดงรายการออเดอร์แยกตาม `PRACTICE` หรือ `REAL` พร้อมปุ่ม **`Reconcile Order`** เมื่อมีออเดอร์ค้างสถานะ
- **System Diagnostics & Audit Trail**: แสดงเหตุการณ์ล่าสุดในระบบเพื่อใช้ตรวจสอบย้อนหลัง

---

## 6. การจัดการสถานะออเดอร์และ Broker Reconciliation

ออเดอร์ทุกใบมี `order_id`, `correlation_id`, `idempotency_key` (กันส่งคำสั่งซ้ำ) และติดตามสถานะตาม Lifecycle:
`CREATED` → `VALIDATED` → `AUTHORIZED` → `SUBMITTED` → `ACCEPTED` / `PENDING` → `SETTLED` / `REJECTED` / `FAILED` / `UNKNOWN`

### แนวทางจัดการเมื่อพบออเดอร์ `PENDING`, `ACCEPTED` หรือ `UNKNOWN`
- **ห้ามส่งคำสั่งซ้ำด้วยความตกใจ**: หากการเชื่อมต่อกับ Broker Bridge ขัดข้องระหว่างส่งคำสั่ง `REAL` ระบบจะบันทึกสถานะเป็น **`UNKNOWN`** และคงวงเงินความเสี่ยง (`open_positions`) ไว้ชั่วคราวแบบ Fail-Closed เพื่อป้องกันการเปิดออเดอร์ซ้อน
- **วิธีตรวจสอบสถานะจริง (Reconciliation)**:
  1. ไปที่แท็บ **Hub** -> เลือกโหมด (`PRACTICE Mode` หรือ `REAL Mode`)
  2. เลื่อนลงไปที่ส่วน **Trade Journal**
  3. กดปุ่ม **"Reconcile Order (...)"** ใต้ออเดอร์นั้น
  4. ระบบจะส่งคำขอแบบ **Read-Only** ไปยัง `POST /api/v1/trading/orders/{order_id}/reconcile` (ฝั่ง Python จะถาม `GET {bridge}/orders/{broker_order_id}` เท่านั้น โดย **ไม่ส่งคำสั่งซื้อซ้ำเด็ดขาด**)
  5. เมื่อได้ผล `SETTLED` หรือ `REJECTED` ระบบจะอัปเดตกำไร/ขาดทุน, ปรับ Risk State + ML Feedback และซิงก์เข้า Room & SQLite ทันที

---

## 7. ความปลอดภัยของข้อมูล (Security & Privacy)

- **ไม่เก็บรหัสผ่าน IQ Option บนมือถือและเซิร์ฟเวอร์**: รหัสผ่านถูกใช้ส่งข้าม Bridge เฉพาะขณะล็อกอินเท่านั้น ไม่บันทึกลง DataStore, Room, SQLite หรือ Log
- **การเข้ารหัสบน Android**:
  - `KeystoreVault`: ใช้ AndroidKeyStore `AES/GCM/NoPadding` 256-bit เข้ารหัส API Token, Telegram Token และ GitHub PAT
  - `IqSessionEncryptedStore`: ใช้ `EncryptedSharedPreferences` (`MasterKey AES256_GCM`) เก็บเฉพาะ Email และ Session Token
- **การยืนยันตัวตน WebSocket & REST**: เมื่อตั้ง `IQ_QUANT_API_TOKEN` ทุก Endpoint และ WebSocket ทั้ง 4 ช่องทางจะตรวจสอบ Header `Authorization: Bearer ...` ด้วย `secrets.compare_digest` (Constant-time) และตัดการเชื่อมต่อด้วย Code `1008` หาก Token ไม่ถูกต้อง
- **SQLite Parameterized Queries**: คำสั่งฐานข้อมูลฝั่ง Python ใช้ Placeholder `?` ทุกจุดและตรวจสอบเส้นทางไฟล์ (`resolve_safe_db_path`) ป้องกัน Path Traversal
- **SSRF Guard บน Bridge URL**: `IQ_OPTION_BRIDGE_URL` อนุญาตเฉพาะ `https://` หรือ `http://127.0.0.1` / `localhost` เท่านั้น และบล็อก Metadata/Link-local IP

---

## 8. รายการ API Endpoints และ WebSocket Channels

### REST API (`http://<host>:8000`)
| Method | Endpoint | คำอธิบาย | Auth |
| :--- | :--- | :--- | :---: |
| `GET` | `/health` | ตรวจสถานะเซิร์ฟเวอร์ Auth, Emergency Stop, REAL Verified | Public |
| `GET` | `/api/v1/market/status` | สถานะตลาด OTC 24/7 และยอดเงิน PRACTICE / REAL | Bearer |
| `GET` | `/api/v1/market/candles` | ดึงแท่งเทียนย้อนหลังตาม `symbol`, `timeframe`, `count` | Bearer |
| `GET` | `/api/v1/assets/otc-scanner` | สแกนคู่เงิน OTC (รองรับ `scan_all_tf=true`, `otc_only`) | Bearer |
| `GET` | `/api/v1/assets/recommended` | ดึงรายการแนะนำสินทรัพย์สำหรับ TF ปัจจุบัน | Bearer |
| `POST` | `/api/v1/analysis/run` | วิเคราะห์อินดิเคเตอร์เชิงปริมาณและ Market Regime | Bearer |
| `POST` | `/api/v1/signals/generate` | สร้างสัญญาณ AI (`CALL` / `PUT` / `NO_TRADE`) | Bearer |
| `GET` | `/api/v1/signals/latest` | ดึงสัญญาณล่าสุดทั้งหมด | Bearer |
| `GET` | `/api/v1/strategies` | ดูรายการกลยุทธ์ทั้ง 8 โมดูลและค่าสถิติ | Bearer |
| `POST` | `/api/v1/strategies/{strategy_id}/toggle` | เปิด/ปิดกลยุทธ์ (บันทึกลง SQLite) | Bearer |
| `GET` | `/api/v1/risk/status` | ดูการตั้งค่า Risk Guard และ Metrics ปัจจุบัน | Bearer |
| `PUT` | `/api/v1/risk/config` | อัปเดต Risk Parameters (บันทึกลง SQLite) | Bearer |
| `POST` | `/api/v1/risk/emergency-stop` | เปิด/ปิด Emergency Stop | Bearer |
| `POST` | `/api/v1/risk/evaluate` | ประเมินคำสั่งกับ Risk Engine โดยไม่ Commit | Bearer |
| `POST` | `/api/v1/backtest/run` | รัน Walk-Forward Backtest | Bearer |
| `POST` | `/api/v1/trading/simulation` | ส่งคำสั่งโหมดจำลอง (`PRACTICE` เสมอ) | Bearer |
| `POST` | `/api/v1/trading/authorize` | ส่งคำสั่งผ่าน 11-Stage Pipeline (`PRACTICE` หรือ `REAL`) | Bearer |
| `POST` | `/api/v1/trading/orders/{order_id}/reconcile` | ตรวจสอบสถานะออเดอร์จาก Broker แบบ Read-Only | Bearer |
| `GET` | `/api/v1/trading/orders` | ดึงประวัติออเดอร์ทั้งหมดหรือตามโหมด | Bearer |
| `GET` | `/api/v1/trading/performance` | สรุปผลการเทรดแยกตาม `PRACTICE` / `REAL` | Bearer |
| `GET` | `/api/v1/ml/status` | ดูสถานะโมเดล ML ปัจจุบันและ Model Drift | Bearer |
| `POST` | `/api/v1/ml/train` | เทรนโมเดล Walk-Forward ใหม่ | Bearer |
| `POST` | `/api/v1/ml/rollback` | ย้อนกลับไปใช้โมเดลเวอร์ชันก่อนหน้า | Bearer |
| `GET` | `/api/v1/broker/session` | ตรวจสถานะการล็อกอิน IQ Option ปัจจุบัน | Bearer |
| `POST` | `/api/v1/broker/login` | ล็อกอิน IQ Option ผ่าน Bridge (Email + Password) | Bearer |
| `POST` | `/api/v1/broker/2fa` | ยืนยันรหัส 2FA OTP | Bearer |
| `POST` | `/api/v1/broker/restore` | กู้คืน Session ที่เข้ารหัสไว้หลังปลดล็อก Biometrics | Bearer |
| `POST` | `/api/v1/broker/logout` | ออกจากระบบ IQ Option และล้างสถานะ REAL | Bearer |

### WebSocket Streams
- `ws(s)://<host>/ws/market?symbol=...&timeframe=...` — สตรีมแท่งเทียนล่าสุด
- `ws(s)://<host>/ws/signals?symbol=...&timeframe=...` — สตรีมสัญญาณ AI ล่าสุด
- `ws(s)://<host>/ws/trading` — สตรีมออเดอร์ล่าสุด (สูงสุด 25 รายการ) เพื่ออัปเดตเข้า Room
- `ws(s)://<host>/ws/system` — สตรีม Emergency Stop, ยอดเงิน และสถานะ `real_verified`

---

## 9. การแก้ไขปัญหาที่พบบ่อย (Troubleshooting)

| อาการที่พบ | สาเหตุที่เป็นไปได้ | วิธีแก้ไข |
| :--- | :--- | :--- |
| แบนเนอร์ขึ้น **Fail-Closed / เชื่อมต่อเซิร์ฟเวอร์ไม่สำเร็จ** | ยังไม่รัน Python Server, URL ผิด, หรือใช้ `localhost` บน Emulator | รัน `uvicorn app.main:app --host 0.0.0.0 --port 8000` และใช้ `http://10.0.2.2:8000` บน Emulator |
| ได้รับ Error **401 / 403** หรือ WebSocket ถูกตัดด้วย Code **1008** | API Bearer Token บนแอปไม่ตรงกับ `IQ_QUANT_API_TOKEN` บนเซิร์ฟเวอร์ | ตรวจสอบค่า `IQ_QUANT_API_TOKEN` และบันทึก Token ใหม่ในแท็บ **Hub -> FastAPI Server & Vault** |
| สถานะล็อกอินขึ้น **`BRIDGE_UNCONFIGURED`** | ยังไม่ได้กำหนด `IQ_OPTION_BRIDGE_URL` หรือ URL ไม่ใช่ HTTPS/localhost | ตั้งค่า `export IQ_OPTION_BRIDGE_URL="https://..."` แล้วรีสตาร์ต FastAPI Server |
| ปุ่มเปิดโหมด **`REAL`** กดไม่ได้หรือถูกปฏิเสธ | ยังไม่ผ่านเกณฑ์ครบทั้ง 5 ข้อ | ตรวจ Checklist ในแท็บ **Risk**: เชื่อม Server, ล็อกอิน IQ Option (`VERIFIED`), เปิด `allow_real_trading`, ปิด Emergency Stop, และยืนยันใน Dialog |
| ออเดอร์ค้างสถานะ **`PENDING`** หรือ **`UNKNOWN`** | Bridge ใช้เวลาประมวลผลนานหรือเน็ตหลุดระหว่างตอบกลับ | กดปุ่ม **"Reconcile Order"** ในแท็บ **Hub -> Trade Journal** ห้ามกดส่งออเดอร์เดิมซ้ำด้วยตนเอง |
| แถบ `MKT/SIG/TRD/SYS` แสดง `OFF` ชั่วคราว | สัญญาณอินเทอร์เน็ตขาดช่วง | ระบบจะเชื่อมต่อใหม่เองอัตโนมัติ (สูงสุดทุก 30 วินาที) หรือกดปุ่มบันทึก/เชื่อมต่อใหม่ในแท็บ Hub |

---

## 10. การรันชุดทดสอบ (Testing & CI)

### ทดสอบฝั่ง Python Engine (`pytest`)
```bash
cd python_engine
pytest -v --tb=short
```
ครอบคลุมการทดสอบ Data Validation, Indicator Calculation, Zero-Leakage ML, Independent Risk Gate, OTC Volatility & Session Scanner, SQLite Restart Persistence, Order Reconciliation และ WebSocket Bearer Auth

### ทดสอบฝั่ง Android (JVM Unit & Robolectric UI)
```bash
# รัน Unit Tests (ไม่ต้องใช้อินเทอร์เน็ต)
./gradlew :app:testDebugUnitTest --tests "com.example.ExampleUnitTest"

# รันชุดทดสอบทั้งหมดรวม Robolectric UI & Room Database
./gradlew :app:testDebugUnitTest
```
และโครงการมี GitHub Actions Workflow ที่ `.github/workflows/ci_android_and_quant.yml` สำหรับรันทดสอบทั้ง Python + Android และสร้าง Debug APK อัตโนมัติทุกครั้งที่ Push โค้ดขึ้น Repository
