# 콜미 R10 스마트 알람 — v9.0

콜미 R10(QRing) 스마트링의 **가속도 × 심박**을 읽어 **얕은 잠일 때 먼저 깨워 주는** 안드로이드 스마트 알람 앱입니다.
기상 완료 뒤에는 링에 저장된 수면 단계 · HRV · 체온 · SpO2 · 심박 이력을 읽어 **Health Connect(→ 삼성 헬스)** 로 넘깁니다.
메인 화면은 **`알람`** 과 **`설정 · 권한`** 두 탭뿐입니다.

> **이 저장소 전체를 그대로 받아(또는 Fork해서) 원하는 기능을 자유롭게 추가 · 삭제해 보세요.**
> `.github/workflows/build-apk.yml` 이 들어 있어서 push만 하면 GitHub Actions가 단위 테스트 + Debug APK 빌드를 자동으로 해 줍니다 (Actions 탭 → `Build Debug APK` → Artifacts `app-debug-apk`).

## 화면은 두 탭

| 탭 | 들어 있는 것 |
|---|---|
| **알람** (기본) | 다음 알람 한 줄 · (꼭 필요할 때만) 1줄 경고 배너 · `+ 알람 추가` · 알람 카드 목록(카드를 누르면 편집, 오른쪽 스위치로 개별 ON/OFF) · 기본 출력 방식(소리 / 진동 / 둘 다 — 새 알람의 기본값) |
| **설정 · 권한** | 권한 · 배터리 최적화 예외 · R10 스캔/MAC · 배터리·헬스 읽기 · Health Connect · 링 저장 이력 동기화(`밤사이 심박 기록 간격 (0x16)`) · `기상 창에서만 R10 연결` · `심박수도 같이 보기` · 현재 상태 · 맨 아래 **접힌 `진단 · 테스트`**(알람 화면/소리 테스트 · 60초 폴링 · 빠른 원시 진단 · RAW 스트림 10초 테스트 · 실험적 RAW 스트림 · 최근 기상 검증 · 로그 보기) |

`알람` 탭 맨 위의 노란 배너는 **권한이 빠졌거나 · R10 주소가 아직 없거나 · RAW 스트림 경고가 있을 때만** 나타나고, 누르면 `설정 · 권한` 탭으로 바로 이동합니다.

## 받아서 설치하기

1. 오른쪽 **Releases** → **v9.0** → `colmi-r10-smart-alarm-v9.0.apk` 다운로드
2. 폰에서 APK를 눌러 설치 → "출처를 알 수 없는 앱 설치" 허용
   - 직접 빌드하고 싶다면: 저장소를 Fork 또는 Clone → **Actions** 탭에서 `Build Debug APK` 실행 → Artifacts `app-debug-apk` zip 안의 `app-debug.apk`
3. 최소 Android 8.0(API 26) · 대상 Android 15(API 35) · 패키지명 `com.colmir10.sleepbridge` · 앱 이름 **콜미 R10 스마트 알람**
   - Release APK는 GitHub Actions가 만든 **일회용 디버그 키**로 서명됩니다 → 먼저 설치된 다른 빌드가 있으면 앱을 한 번 제거하고 설치하세요. (직접 로컬 빌드하면 내 디버그 키로 서명되어 덮어쓰기 설치됩니다)

## 첫 설정 체크리스트 (꼭!)

1. **권한 — `설정 · 권한` → `1. 권한 · 배터리 최적화 예외`** (Android 14+ 에서 잠금화면 알람이 정확히 울리려면 필수)
   - **알림**(Android 13+) · **근처 기기(블루투스)** → `권한 요청` 버튼
   - **정확한 알람 · 전체 화면 알림**(Android 14+) → `정확한 알람 · 전체 화면 권한 확인` 버튼 → 설정 열기로 허용
     (이 둘이 없으면 정각에 울리지 않거나, 잠금화면 위에 알람 화면이 바로 뜨지 않습니다)
   - **배터리 최적화 예외** → `배터리 최적화 예외 설정 열기` 로 허용 (밤새 감시가 끊기지 않게)
2. **R10 연결 — `설정 · 권한` → `2. 콜미 R10 연결`**
   - QRing 앱은 완전히 종료(R10은 BLE 연결 1개만 허용) → `R10 스캔 (10초)` → 목록에서 R10 선택
   - 스캔에 안 잡히면 MAC 주소(예 `AA:BB:CC:DD:EE:FF`)를 직접 입력해 `MAC 주소 저장`
3. **삼성 헬스 연동 — `설정 · 권한` → `3. 배터리 · 헬스 데이터`**
   - `Health Connect 권한 요청` 으로 6종(심박 · SpO2 · 걸음 · 수면 · HRV · 체온) 허용
   - **삼성 헬스 → 개인정보 → 건강 및 웰니스 관련 민감정보 처리 동의 ON** (이게 꺼져 있으면 기록이 있어도 삼성 헬스 수면 탭이 비어 있습니다)
4. **알람 만들기 — `알람` 탭 → `+ 알람 추가`**
   - 시각 · 요일(하나도 고르지 않으면 1회성) · 라벨 · 기상 창 5~60분 · 민감도 · 스누즈 · 그 알람의 출력 방식(소리 / 진동 / 둘 다) · 알람 소리
5. **`RAW 스트림` 은 기본 OFF 그대로 두세요**
   - `설정 · 권한` 맨 아래 `진단 · 테스트 ▸ 펼치기` 안의 `실험적: RAW 스트림 (실시간 움직임)` 을 켜면 링이 **`GATT 147`**(연결 타임아웃)로 멈출 수 있습니다. 그때는 **충전기에 잠깐(수초) 올렸다 떼면** 리셋됩니다.
   - OFF 상태의 기본 경로(`0xA1 0x03` 단발 폴링 + `0x69` 심박)는 실기에서 정상 동작이 확인된 경로입니다.

## 처음 켠 뒤 한 번 확인하면 좋은 것

- `알람` 탭에 다음 알람이 한 줄로 보이고 노란 경고 배너가 없으면 설정이 다 된 것입니다.
- `설정 · 권한` → `진단 · 테스트` → `알람 화면 미리보기 (바로 열기)` 로 알람 화면 · 소리 · 진동 · `밀어서 기상 완료` 를 미리 체험할 수 있습니다(실제 알람 예약에는 영향 없음).
- `밤사이 심박 기록 간격 (0x16)` 은 `3-1. 링 저장 이력 동기화` 아래에 있고 기본 **5분**입니다(5분 / 10분 / 30분 / 링 값 유지).

## 이번 버전 v9.0 에서 바뀐 것

- **메인 화면을 알람만 남기고 정리** — 탭 1 `알람` 에는 다음 알람 한 줄 · 경고 배너(필요할 때만) · 알람 목록 · `+ 알람 추가` · 기본 출력 방식만.
- **탭 2 `설정 · 권한`** 으로 권한 · R10 연결 · 배터리/헬스 데이터 · Health Connect · 링 저장 이력 동기화 · `기상 창에서만 R10 연결` · `심박수도 같이 보기` · 현재 상태를 모두 옮김.
- **`진단 · 테스트`** 는 `설정 · 권한` 맨 아래의 **접히는 섹션(기본 접힘)** 으로 이동 — 알람 화면/소리 테스트 · 60초 폴링 · 빠른 원시 진단 · RAW 스트림 10초 테스트 · 실험적 RAW 스트림 토글(기본 OFF) · 최근 기상 검증 · `로그 보기`.
- 탭을 오가도 진행 중인 감시·테스트 코루틴과 결과는 그대로 유지됩니다(화면을 다시 만들지 않음). v8.7 의 `진단 · 테스트` 탭을 보던 상태로 화면이 회전되면 `설정 · 권한` 탭으로 이어서 엽니다.
- 기능 · 저장 키 · Health Connect 권한 · 알람 동작은 v8.9 와 동일합니다(같은 키로 서명한 로컬 빌드는 덮어쓰기 설치해도 설정 유지).

---

# 부록 — 개발자용 상세 기록 (v1 ~ v8.9)

아래 기록은 v8.x 당시의 화면 이름(`알람` / `진단 · 테스트` 탭) 기준으로 쓰여 있습니다. v9.0 에서 `진단 · 테스트` 탭의 내용은 모두 `설정 · 권한` 맨 아래 접힌 `진단 · 테스트` 섹션으로, 나머지 설정은 `설정 · 권한` 탭으로 옮겨졌습니다(동작·프로토콜·저장 키는 그대로).

## 1. 무엇을 하는 앱인가 (30초 요약)

1. **스마트 알람 (v6 핵심, v8에서 다중 알람으로 확장)** — 기상 창 `[목표 시각 - 창 길이, 목표 시각]` 안에서 30초 구간(epoch)마다 R10 가속도 활동도(M) × 심박 상승(ΔHR) **교호작용 점수**를 계산해 얕은 잠이면 먼저 깨웁니다(`SmartAlarmEngine`). v8.8부터 지속 판정은 **최근 4구간(30초 × 4 ≈ 2분) 슬라이딩 창** 안의 초과 횟수(보통 2회)로 보고, 창 길이는 알람마다 **5~60분** 중 고를 수 있습니다. **요일·시간별 알람을 여러 개** 두고 켜진 것 전체 중 가장 가까운 1건을 예약하며, 목표 시각 정각에는 **백업 알람이 무조건** 울립니다(`AlarmManager.setAlarmClock`).
2. **잠금화면 전체 화면 알람 (`AlarmRingingService` → `AlarmActivity`)** — 그 알람에 지정한 소리(기본 / 시스템 알람음 / 내 음악 파일)를 알람 스트림(`USAGE_ALARM`)으로 45초 페이드인 재생 + 약→강 진동. **v8.4 부터는 출력 방식(`소리` / `진동` / `둘 다`)을 알람마다 따로 고르고**(알람 편집 다이얼로그 · 알람 카드 배지), 그 알람이 스마트·백업·스누즈로 울릴 때 그 알람의 방식을 따릅니다(이전 알람은 전역 기본값 폴백). v8.1 부터는 **알람 울림 자체를 전용 포그라운드 서비스가 맡아** 잠금·화면 꺼짐 상태에서도 정각에 소리·진동이 울리고, `fullScreenIntent` 알림이 잠금화면 위에 `AlarmActivity` 를 띄웁니다. **`기상 완료`는 오른쪽으로 80% 이상 밀어야 하는 슬라이드**, **`스누즈 (N분)`는 슬라이드 위의 작고 낮은 알약 버튼**입니다. 뒤로가기로는 꺼지지 않습니다.
3. **기상 완료 → 자동 이력 동기화 → 기상 검증** — `기상 완료`를 누르면 R10에 연결해 저장 이력(수면 0x27 · HRV 0x39 · 체온 0x25 · SpO2 0x2A · 심박 0x15 + 오늘 걸음 0x43)을 90초 제한 안에 동기화하고, 알람이 울린 시각의 0x27 수면 단계와 대조해 **`최근 기상 검증`** 한 줄을 남깁니다(`SmartAlarmVerifier`).
4. **R10 읽기** — 가속도 `0xA1 0x03` 단발 요청-응답 폴링(v8.5: 원본 hex·고정 진단) 또는 **실험적 RAW 스트림 `A1 04 04`**(v8.6 도입 · **v8.7부터 기본 OFF** — `진단 · 테스트` 탭 토글 · 창 안에서만 · `A1 01/02/03/05` 1 Hz 푸시의 `A1 03` 을 3축 σ 활동도로 결선), 배터리 `0x03`, 실시간 심박 `0x69` type 1(+`0x1E 0x03` 조회 → **`0x9E` 회신**의 byte[1] BPM, v8.5), 실시간 SpO2 `0x69` type 3, 오늘 걸음 `0x43`, 심박 로그 설정 `0x16`(v8.6 · v8.9부터 동기화 때 선택 간격 5/10/30분·링 값 유지로 read-modify-write · 기본 5분), 저장 이력 Big Data `0xBC`(수면 `0x27` · 체온 `0x25` · SpO2 `0x2A`) + HRV `0x39` + 심박 이력 `0x15`.
5. **Health Connect(→ 삼성 헬스) 직접 기록** — 6권한(`WRITE_HEART_RATE` · `WRITE_OXYGEN_SATURATION` · `WRITE_STEPS` · `WRITE_SLEEP` · `WRITE_HEART_RATE_VARIABILITY` · `WRITE_BODY_TEMPERATURE`). Health Connect가 없거나 권한이 없으면 로그만 남기고 조용히 건너뜁니다.
6. **최소 상시 알림 (v5.1)** — 포그라운드 알림은 `대기 중` / `준비 중` / `동작 중` + R10 배터리 %만 표시하고 문구가 바뀔 때만 `notify()` 합니다.

**v7에서 제거한 것 (Sleep as Android)**: `SleepBroadcastReceiver` · `SleepWearableApi` · `SleepExtraMapping` · `CHECK_CONNECTED`/`START_TRACKING`/`STOP_TRACKING`/`DATA_UPDATE`/`HR_DATA_UPDATE`/`EXTRA_DATA_SPO2` 브로드캐스트 · 매니페스트 `<queries>`의 `com.urbandroid.sleep` · 패키지명/DIY 안내·`패키지명 복사` 버튼 · `Sleep as Android 테스트 전송` 버튼 · 수동 `서비스 시작`(Sleep 추적) 버튼 · Sleep 전용 기상 창 `30/45/60분` 라디오 · Sleep 추적 루프(`MotionAggregator`·`WakeWindow` 순수 Kotlin 로직과 그 단위 테스트는 유지). `기상 창에서만 R10 연결` 토글은 스마트 알람 섹션 안으로 옮겨 그대로 유지합니다.

**실험적 RAW 스트림 (v8.6 도입 → v8.7 기본 OFF)**: `0xA1 0x04 0x04` RAW 스트림은 기상 창 안에서만 씁니다. `0xA1 0x03` 단발 폴링은 링의 캐시값만 돌려주지만(고유 1개 · σ3축 0.000), RAW 스트림 중에는 링이 1 Hz로 변하는 `A1 01/02/03/05` 를 푸시하기 때문입니다. 다만 2026-12-28 23:37 이 R10에서 `RAW 스트림 10초 테스트`가 링을 멈춰 `GATT 상태 147`로 연결이 안 되고 충전기에 올렸다 떼기 전까지 풀리지 않은 것이 확인되어, **v8.7부터 기본 OFF**입니다(토글은 `진단 · 테스트` 탭 · 저장된 사용자 값은 그대로 유지). OFF = `0xA1 0x03` 단발 폴링 + `0x69` 심박(창 안 2분 주기) — 이 경로는 2026-12-28 실기에서 정상 확인(가속도 샘플 23개 · 고유 23개 · σ3축 10.242 · 심박 77/79/77/77 bpm). RAW 스트림을 직접 켰을 때는 R10/R11/R12 가 정지 시 웨지될 수 있어(ha-colmi-ble v0.7.2, 2026-12-13) `A1 02` 대신 **재부팅 `08 01`** 을 best-effort 로 보내고, 비정상 종료 시에는 **기상 완료 자동 이력 동기화를 먼저** 시도한 뒤 정지합니다. 근거·한계는 `ColmiProtocol.kt` 맨 위 주석과 12절 참고.

**사용하지 않는 명령(의도적 제외)**: `0x69` type-13(시간제한 RAW 스트림)은 R10/R11/R12 에서 ~15초에 1패킷만 온다는 필드 보고(2026-12-10) 때문에 넣지 않았습니다. `A1 02` 정지 프레임은 상수로만 남기고 전송하지 않습니다(R10/R11/R12 웨지). 스트레스(`0x37`/`0x69` type 8)·혈압·혈당·ECG·피로도·건강검진은 R10 실기 검증 근거가 없거나 값 의미가 불확실해 넣지 않았습니다.

---

## 2. 준비물

- 안드로이드 폰 (8.0 이상) — Sleep as Android는 더 이상 필요 없습니다
- 콜미 R10 링 (QRing 앱으로 설정해 둔 링, MAC 예: `AA:BB:CC:DD:EE:FF`)
- GitHub 계정 (무료) — 빌드는 GitHub Actions가 대신 해 줍니다. PC에 Android Studio가 없어도 됩니다.

---

## 3. 1단계 — GitHub 저장소에 올리기

이 `colmi-r10-sleep-bridge` 폴더를 **폴더 구조 그대로** GitHub 새 저장소(예: `colmi-r10-sleep-bridge`)에 올립니다.

- 가장 쉬운 방법: GitHub Desktop에 폴더를 끌어다 놓고 Commit → Push (`.github` 숨김 폴더가 자동으로 포함됩니다).
- git 명령이 익숙하면:
  ```bash
  cd colmi-r10-sleep-bridge
  git init -b main
  git add .
  git commit -m "Colmi R10 Smart Alarm"
  git remote add origin https://github.com/<내계정>/colmi-r10-sleep-bridge.git
  git push -u origin main
  ```
- 웹에서 올릴 때는 "Upload files"에 압축을 푼 폴더의 **내용물 전부**를 끌어다 놓습니다. `.github`(숨김 폴더)가 빠지기 쉬우니, 올린 뒤 저장소에 `.github/workflows/build-apk.yml`이 보이는지 꼭 확인하세요.

처음 만든 저장소라면 **Actions** 탭에서 "I understand my workflows, go ahead and enable them"을 눌러 워크플로를 켜 주세요.

---

## 4. 2단계 — GitHub Actions에서 APK 받기

`.github/workflows/build-apk.yml`은 `push` 할 때마다 자동으로:

1. JDK 17 설정
2. Gradle 8.10.2 설치 (`gradle/actions/setup-gradle@v4` — 이 저장소에는 Gradle 래퍼(`gradlew`, `gradle-wrapper.jar`)를 일부러 넣지 않았습니다)
3. `gradle test assembleDebug` 실행 (단위 테스트 + debug APK 빌드)
4. `app/build/outputs/apk/debug/app-debug.apk`를 Artifact `app-debug-apk`로 업로드

받는 순서:

1. GitHub 저장소 → **Actions** 탭 → **Build Debug APK** → 맨 위 최신 실행(초록 체크가 되어야 성공)
2. 페이지 아래 **Artifacts** → `app-debug-apk` 다운로드 (zip 파일로 내려옵니다)
3. zip을 풀면 `app-debug.apk`
4. 폰으로 옮깁니다 (카카오톡 "나에게 보내기", 메일 첨부, USB 케이블 등)
5. 폰에서 APK를 눌러 설치 → "출처를 알 수 없는 앱 설치"를 허용 → 설치
   - **버전 업데이트 설치 참고**: GitHub Actions의 디버그 빌드는 실행마다 새 디버그 키스토어로 서명하므로, 이전에 받은 APK(v6 등)와 서명 인증서가 다릅니다. Android는 같은 패키지 업데이트에 같은 인증서를 요구하므로 이전 빌드 위에 그대로 "덮어쓰기 설치"하면 설치가 거부됩니다. 이전 앱을 **제거한 뒤** 새 APK를 설치해야 하며, 앱 내부 설정(링 주소·토글)은 초기화되고 권한도 다시 허용해야 합니다(Health Connect에 이미 기록된 데이터는 유지).

> 로컬에서 직접 빌드하려면: Android SDK(플랫폼 35)와 JDK 17, Gradle 8.10.2가 있으면 이 폴더에서 `gradle test assembleDebug` 한 줄이면 됩니다.

---

## 5. 3단계 — 앱 첫 설정 (폰에서)

> v8.7부터 메인 화면은 **`알람`(홈 · 기본 탭)** 과 **`진단 · 테스트`** 두 탭입니다. 아래 1~7 은 기본 탭인 `알람` 탭에서 합니다(테스트·진단 버튼 · RAW 스트림 토글 · 최신 기상 검증 · `로그 보기`는 `진단 · 테스트` 탭).

1. **권한 요청 (근처 기기 · 알림)** 버튼 → "허용"
   - Android 12 이상: 근처 기기(블루투스 스캔/연결), Android 13 이상: 알림
   - Android 11 이하: 위치 권한(블루투스 스캔에 필요)
2. **배터리 최적화 예외 설정 열기** → "허용"
   - 이게 안 되어 있으면 밤중에 알람 감시 서비스를 시작하지 못하거나 폰이 잠자다 앱을 재울 수 있습니다(Android 12+ 백그라운드 제한).
   - 삼성·샤오미 등 제조사 폰은 "배터리 사용량 최적화 → 제외", "자동 실행 허용"도 추가로 켜 두는 것이 안전합니다.
3. **QRing 앱을 완전히 종료**합니다 (최근 앱에서 밀어 닫기, 또는 설정 → 앱 → QRing → 강제 종료).
   - R10은 **BLE 연결을 한 번에 1개만** 허용합니다. QRing 앱이 붙어 있으면 이 앱이 연결하지 못합니다.
4. **R10 스캔 (10초)** → 목록에서 R10을 누르거나, 스캔에 안 나오면 MAC 주소를 직접 입력해 저장
   - R10은 광고를 거의 하지 않아 스캔에 안 잡힐 수 있습니다. 그 대신 QRing 앱이나 폰의 블루투스 설정에서 주소를 확인해 입력하고 **MAC 주소 저장**을 누르세요.
5. **스마트 알람 (`4. 스마트 알람`)**: 처음 설치하면 **`07:00 매일` 알람 1개가 꺼진 상태**로 들어 있습니다. **`+ 알람 추가`**로 알람을 만들거나 카드를 눌러 편집하세요(시각 · 라벨 · 반복 요일/프리셋 · 기상 창 5~60분 5분 간격(기본 25, v8.8부터 — 예전 15/25/30/45분 포함) · 민감도 · 스누즈 5/10분 · 이 알람의 알람 소리 · 삭제). 카드 오른쪽 **스위치로 알람별 ON/OFF**. 요일을 하나도 고르지 않으면 **1회성** 알람이 되어 한 번 울린 뒤 자동 OFF 됩니다. 상단 상태 줄에 **가장 가까운 다음 알람 1건**이 표시됩니다(`다음 알람: 12/28 (월) 06:25 · 평일 · 평일 출근 · 창 06:00~06:25 · BLE 기상 창에서만 · 민감도 보통`). 맨 위 **알람 출력 방식**에서 **`소리` / `진동` / `둘 다`**(기본 `둘 다`)를 고르면 모든 알람(스마트·백업·스누즈·테스트)이 그 방식으로 울립니다.
6. **정확한 알람 · 전체 화면 권한 확인** 버튼으로 권한을 점검합니다(⚠ 경고가 보이면 설정 열기로 허용). 알람을 처음 켜거나 저장할 때도 권한이 없으면 안내가 뜽니다. **Android 14+ 에서 전체 화면 알림이 꺼져 있으면** 알람 섹션에 빨간 ⚠ 경고와 **`전체 화면 알림 허용하기`** 버튼이 자동으로 나타납니다(설정 → 앱 → 특수 권한 → 전체 화면 알림). 소리·진동은 이 권한과 무관하게 정각에 울리지만, 권한이 꺼져 있으면 잠금화면 위 알람 화면이 바로 뜨지 않을 수 있습니다.
7. **`기상 창에서만 R10 연결`** 토글(기본 ON)
   - ON = 기상 창 `[목표 - 창 길이, 목표]` 안에서만 R10에 연결해 링 배터리를 아낍니다.
   - OFF = 밤새 R10 연결을 유지해 창 시작 전부터 기준선(움직임·심박)을 쌓습니다.

---

## 6. 스마트 알람 설정 요약

**점수식 (`SmartAlarmEngine`, 순수 Kotlin)**

| 기호 | 정의 |
|---|---|
| `M` (움직임) | 구간 안 **3축 가속도 벡터의 축별 표준편차를 합친 σ** `sqrt(σx²+σy²+σz²)` (m/s² — v8.2 부터. v8.1 까지는 `|a|` 크기의 표준편차라 회전에 불변)를 조용한 기준선에 대해 정규화: `clamp((σ - 기준선) / (0.60 - 기준선), 0, 1)` · 기준선 = 지금까지 구간 σ의 **25번째 백분위**, `0.08 ~ 0.25 m/s²`로 제한 (이력이 없으면 바닥값 `0.08`) · 유효 구간은 샘플 10개 이상 |
| `ΔHR` | 최근 4분(240초) 이내의 실시간 심박(0x69 type 1) − **안정 심박 기준선**(첫 측정값; 올라가지 않고 6회 연속 낮을 때만 내려감) · 심박이 없거나 오래되면 `null` |
| `H` (심박) | `clamp(ΔHR / ΔHR_ref, 0, 1)` · `ΔHR ≤ 0`이면 0 |
| **교호작용** | `0.40 × M × H` — **`M ≥ 0.25` AND `ΔHR ≥ +2bpm` 일 때만** 활성 · 둘 중 하나만 움직이면 0 |
| **score** | `0.40×M + 0.20×H + 교호작용` (가중치 합 1.00, 최대 1.00) |
| **임계** | `threshold × (1 - relaxFraction × progress)` — 창 끝(progress 1)에 가까울수록 임계를 완화 |

**트리거 규칙**

1. **강한 교호작용 즉시 트리거 (1구간 = 30초)**: `score ≥ 임계` AND `M ≥ 0.50` AND `ΔHR ≥ fastHrDeltaBpm`.
2. **지속 트리거 (v8.8: 최근 2분 슬라이딩 창)**: `score ≥ 임계` 또는 `M ≥ 0.60 & ΔHR < +2bpm(움직임만↑)` 상태가 **최근 4구간(30초 × 4 ≈ 2분)** 안에 필요 횟수 이상 나오면 발동 — 심박을 읽는 중 `persistenceWithHr`(보통 2회), 심박이 없으면 `persistenceWithoutHr`(보통 3회). 한 구간 잠깐 조용해도 예전처럼 0으로 리셋되지 않고 앞선 초과가 창에 남습니다(고립된 1회는 여전히 발동 안 함, 4구간이 지나면 창에서 밀려남).
3. **심박이 기준선보다 낮으면 억제** (`ΔHR ≤ -2bpm`): 단 **최근 4구간(약 2분) 창이 모두 `M ≥ 0.85`** 이면 강한 움직임으로 인정해 깨웁니다.
4. 움직임만↑이면 교호작용이 0이라 `score ≤ 0.40` — 보통 임계 `0.55`를 넘지 못해 **한 번의 뒤척임으로는 깨지 않습니다**. 데이터 없는 구간(샘플 < 10)은 "초과 아님"으로 슬라이딩 창에 기록됩니다.
5. **창 시작 전** 구간(밤새 연결 모드)은 트리거 없이 기준선만 쌓고, 창 안 구간은 매 30초마다 결정 이유를 로그로 남깁니다: `score=0.85 (M=0.90, ΔHR=+7.0, 교호작용=+0.31) → 기상 트리거 (강한 교호작용: 움직임↑+심박↑)` / `보류: 움직임만↑ 심박 변화 없음 (최근 2분 1/2회) …` / `score=0.55 (M=1.00, ΔHR=+2.0, 교호작용=+0.10) → 기상 트리거 (최근 2분 2/2회 — 기상 발동)`. (창 안내의 `최근 2분 N/M회` 에서 N = 최근 4구간 창 안의 초과 횟수, M = 필요한 횟수.) v8.2 부터는 창 안 **1분마다**(창 전 10분마다) 가속도 진단 한 줄도 남깁니다: `가속도 진단: 샘플 183개 · 고유 177개 · |a| 9.72~10.31 (평균 9.99) · σ3축 0.048 · σ|a| 0.031 · 최대 축변화 0.12 m/s²` (고유 1개면 센서 값 고정).

**민감도 프리셋**

| 프리셋 | 임계 | ΔHR 정규화 기준 | 즉시 트리거 최소 ΔHR | 창 끝 완화 | 지속 — 최근 4구간 창 안 필요 횟수(심박 있음 / 없음) |
|---|---|---|---|---|---|
| 낮음 | 0.66 | 10 bpm | +5 bpm | 20% | 3 / 4 구간 |
| **보통(기본)** | **0.55** | **8 bpm** | **+4 bpm** | **25%** | **2 / 3 구간** |
| 높음 | 0.45 | 6 bpm | +3 bpm | 30% | 2 / 2 구간 |

**예약 (`AlarmScheduler` · `AlarmReceiver`, `AlarmManager.setAlarmClock`)**

- **v8 다중 알람 선택** — 켜진(`enabled`) 알람 전체 중 **목표 시각이 가장 먼저 오는 알람 1건**만 감시 시작 + 백업으로 예약합니다(`AlarmPlanMath.planNext`). 목표 시각이 같으면 목록에서 앞의 알람을 촣니다. 알람을 추가·수정·삭제·토글하거나 부팅/시각 변경/기상 완료 때마다 매번 다시 계산합니다.
  - 반복 알람 = 다음 활성 요일의 `hour:minute`(자정 넘김·주말→월요일 그대로 처리), 1회성(`repeatDaysMask == 0`) = 오늘 남은 시각이 있으면 오늘, 지났으면 내일 같은 시각.
  - 예약 intent 에 **알람 ID(`EXTRA_ALARM_ID`)** 를 실어, `AlarmReceiver`·`BridgeForegroundService`·`AlarmActivity` 가 **그 알람의** 창 길이 · 민감도 · 스누즈 · 소리 · 라벨 · **출력 방식(`outputMode`, v8.4)** 을 그대로 씁니다. 스누즈 예약도 같은 `alarmId` 를 유지해 같은 출력 방식을 보존합니다.
  - **기상 완료** 시: 남은 스누즈·백업 취소 → **그 알람이 1회성이면 그 알람만 OFF** → `max(지금, 목표 시각) + 1초` 이후의 다음 알람을 재예약 → 자동 이력 동기화·기상 검증.
- **감시 시작** — 그 알람의 기상 창 시작(`target - window`) 또는 밤새 연결 시작(창 시작 - 8시간, 이미 지났으면 지금)에 포그라운드 서비스를 스마트 알람 모드로 깨워 R10 가속도(`0xA1 0x03`) 폴링 + 실시간 심박(창 안 2분 · 창 전 5분 간격, 한 번 최대 20초 · 값이 없으면 정지 후 1회 재시도 — v8.2)을 읽습니다.
- **백업 알람** — 목표 시각 정각. BLE 가 끊겼거나 링 배터리가 0%여도 무조건 울립니다.
- **스누즈 (그 알람의 5분/10분)** · **테스트 알람 (10초 후 / 테스트 스누즈 10초)**.
- 부팅(`BOOT_COMPLETED`) · 시각/시간대 변경 · 앱 업데이트 후 켜진 알람이 있으면 가장 가까운 알람을 다시 예약합니다.
- **권한** — `USE_EXACT_ALARM`(Android 13+, 알람 앱 자동 부여) · `SCHEDULE_EXACT_ALARM`(Android 12~12L) · `USE_FULL_SCREEN_INTENT` · `VIBRATE` · `RECEIVE_BOOT_COMPLETED` · `FOREGROUND_SERVICE_MEDIA_PLAYBACK`(v8.1). Android 12+ 에서 `canScheduleExactAlarms()` 가 false면 `setAndAllowWhileIdle` 로 대체 예약하고 앱 화면에 ⚠ 경고를 보여 줍니다. Android 14+ 전체 화면 인텐트 권한은 `canUseFullScreenIntent()` 로 **실제로** 확인해, 꺼져 있으면 메인 화면에 강조 경고 + **`전체 화면 알림 허용하기`** 버튼(`Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT`)을 보여 줍니다.

**알람 소리 · 전체 화면 (`AlarmRinger` · `AlarmActivity`)**

- **알람 소리 선택(알람마다)**: 기본 `기본 알람음` / **시스템 알람음 선택**(`RingtoneManager.ACTION_RINGTONE_PICKER`, `TYPE_ALARM`) / **내 음악 파일 선택**(`ACTION_OPEN_DOCUMENT audio/*` + `takePersistableUriPermission` — 재부팅 후에도 유지). 고른 소리를 못 열면 기본 알람음(`TYPE_ALARM`) → 기본 알림음(`TYPE_NOTIFICATION`) 순서로 조용히 넘어갑니다.
- **출력 방식 선택(알람마다 — v8.4)**: `AlarmItem.outputMode` (`SOUND_ONLY` = `소리`, `VIBRATE_ONLY` = `진동`, `SOUND_AND_VIBRATE` = `둘 다`). 편집 다이얼로그에서 고르고, 값이 없는 이전 알람(null)은 전역 `BridgePrefs.alarmOutputMode`(새 알람 기본값, 없으면 `둘 다`)를 따른다. `진동`인 알람은 편집 다이얼로그의 소리 줄에 "이 알람은 진동만 — 소리는 울리지 않음; 소리/둘 다로 바꾸면 쓰입니다" 안내가 붙고 소리 선택 값은 그대로 보존된다.
- 재생은 `AudioAttributes.USAGE_ALARM`(무음/진동 모드에서도 알람 스트림) + `MediaPlayer` 반복, **45초 동안 음량 0.05 → 1.0 페이드인**, 진동은 약(90)→강(255)으로 커지는 파형 반복.
- 잠금화면 전체 화면 `AlarmActivity`: 큰 시각 · `콜미 R10 스마트 알람 · <라벨>` · `얕은 잠 감지 기상` / `목표 시각 기상` / `스누즈 기상` · 트리거 요약(`score`, `M`, `ΔHR`, 민감도, 반복 요약) · **v8 오터치 방지 UI** — 아래의 **작고 낮은 알약형 `스누즈 (N분)` 버튼**(높이 40dp, `wrap_content`, 은은한 테두리 · 한 번 탭으로 바로 스누즈)과 **`밀어서 기상 완료 >>>` 슬라이드**(`SlideToDismissView`, 높이 76dp). 슬라이드는 왼쪽 원형 핸들을 오른쪽으로 **80% 이상** 밀면 진동 피드백과 함께 기상 완료가 발동하고, 그 전에 손을 떼면 `ValueAnimator` + OvershootInterpolator 로 왼쪽으로 탄성 복귀합니다. 진행도에 따라 안내 문구가 사라지며, 접근성 `contentDescription`·`ACTION_CLICK` 을 지원합니다. 뒤로가기로는 꺼지지 않습니다.

**알람 울림 서비스 (`AlarmRingingService` · `AlarmActions`, v8.1)**

- **모든 발동 경로가 서비스를 거친다** — `AlarmReceiver` 의 `ACTION_BACKUP_ALARM` · `ACTION_SNOOZE_ALARM` · `ACTION_TEST_ALARM`(+ `goAsync()`), `BridgeForegroundService.fireSmartTrigger`(스마트 감지), `AlarmActivity` 의 테스트 미리보기 → 모두 `AlarmRingingService.start()` → `startForegroundService()` → `startForeground()`.
- **포그라운드 서비스** — `foregroundServiceType="mediaPlayback"` + `FOREGROUND_SERVICE_MEDIA_PLAYBACK`. `startForeground()` 로 알림 ID **2001**(`AlarmNotifier` 와 동일) · `IMPORTANCE_HIGH` · `CATEGORY_ALARM` · `VISIBILITY_PUBLIC` · `fullScreenIntent` → `AlarmActivity` · 탭하면 `AlarmActivity` · 액션 버튼 **`스누즈 (N분)`** / **`기상 완료`**(테스트는 `스누즈 (10초)`) · `setForegroundServiceBehavior(IMMEDIATE)`.
- **새 채널** — `smart_alarm_fullscreen_v2`(기존 `smart_alarm_fullscreen` 은 생성 후 수정 불가라 삭제하고 새로 만듬): `lockscreenVisibility = VISIBILITY_PUBLIC` · `setBypassDnd(true)`(방해 금지 모드 우회 — 알림 정책 접근 권한이 없으면 시스템이 조용히 무시) · `IMPORTANCE_HIGH` · 소리/진동 없음(소리는 서비스의 `AlarmRinger` 가 `USAGE_ALARM` 으로 재생).
- **WakeLock** — 알람이 울리는 동안 `PARTIAL_WAKE_LOCK`(최대 30분) + 꺼진 화면을 실제로 깨우는 `SCREEN_BRIGHT_WAKE_LOCK | ACQUIRE_CAUSES_WAKEUP | ON_AFTER_RELEASE`(8초 자동 해제). 기상 완료·스누즈·서비스 종료 시 `try/finally` 로 즉시 해제.
- **중복 재생 방지** — `AlarmRingRequest.sessionKey = "kind|triggerAtMs|alarmId"`. 같은 세션이면 서비스가 소리를 다시 시작하지 않고(이미 `isRinging` 이면 `start()` 자체가 아무 일도 하지 않음), `AlarmActivity` 는 열릴 때 같은 요청으로 "울려 주세요"만 다시 알릴 뿐 자기 `AlarmRinger` 를 갖지 않습니다.
- **안전장치(폴백)** — Android 14/15 `ForegroundServiceStartNotAllowedException` 등으로 서비스 시작·`startForeground` 가 실패하면 같은 프로세스에서 `AlarmNotifier.show()` + `AlarmRinger` 로 폴백한다. 같은 세션에서 `Activity ↔ Service` 왕복이 생기지 않도록 직접 `startActivity` 는 새 세션일 때만 시도.
- **기상 완료 / 스누즈 (`AlarmActions`)** — 슬라이드·스누즈 버튼과 알림 액션 버튼(`ACTION_NOTIF_DISMISS` / `ACTION_NOTIF_SNOOZE` → `AlarmReceiver`)이 같은 로직을 쓴다. 둘 다 먼저 `AlarmRingingService.stop()`(소리·진동·알림·WakeLock·포그라운드 정지 + 폴백 정리)을 호출하고, 기상 완료면 남은 예약 정리 · 1회성 OFF · 다음 알람 예약 · 자동 이력 동기화, 스누즈면 백업 취소 후 스누즈 예약(테스트는 10초 뒤 테스트 알람 재발동). 알림 버튼으로 처리하면 열려 있는 `AlarmActivity.finishIfActive()` 도 닫는다. 같은 세션 2초 이내 중복 탭은 무시.
- **잠금화면 표시** — `AlarmActivity` 는 `setShowWhenLocked(true)` + `setTurnScreenOn(true)` + `FLAG_KEEP_SCREEN_ON` + `FLAG_ALLOW_LOCK_WHILE_SCREEN_ON`(API 26은 `FLAG_SHOW_WHEN_LOCKED | FLAG_TURN_SCREEN_ON`)만 쓰고, 매니페스트에 `showOnLockScreen="true"` 도 추가. v8 까지 있던 `KeyguardManager.requestDismissKeyguard()` 는 **완전히 제거** — 삼성 One UI 보안 잠금화면(PIN/패턴/지문)에서 잠금 해제 프롬프트를 띄우고 화면이 뒤로 가버려 "해제해야 알람이 보이는" 원인이었다.

**기상 후 자동 동기화 + 검증 (`SmartAlarmVerifier`)**

- **`기상 완료`**(슬라이드) → 남은 스누즈·백업 알람 취소 → (1회성 알람이면 OFF) → 다음 활성 알람 예약 → 서비스가 R10에 연결해 이력 동기화 실행(수면 0x27 · HRV 0x39 · 체온 0x25 · SpO2 0x2A · 심박 0x15 + 오늘 걸음 0x43, 전체 90초 제한) → 읽은 0x27 수면 단계로 **알람이 울린 정확한 시각**의 단계를 대조하고 HRV·체온은 ±45분 슬롯에서 가장 가까운 값을 붙입니다.
- 저장·표시: `최근 기상 검증: 06:12 (목표 06:25, 13분 전) · R10 단계: 얕은 잠 · 점수 0.71 (움직임↑ · 심박 +6bpm) · 민감도 보통 · 유지 추천`
- 민감도 조언: 깊은 잠에서 스마트 트리거 → **`민감도 낮추기 고려`**, 목표 시각 백업으로 울림 → **`민감도 높이기 고려`**, 그 외 → **`유지 추천`**.
- 설정 **`기상 완료 시 자동 이력 동기화 (기본 ON)`** 을 OFF로 두면 기상 완료 시 동기화·검증을 건너뜁니다.

---

## 7. 알람 화면 · 스누즈 체험 테스트 (v7/v8/v8.1/v8.4)

**`진단 · 테스트` 탭**의 **`5. 알람 화면 · 소리 테스트`** — 테스트 소리는 **가장 가까운 활성 알람의 소리**(활성 알람이 없으면 첫 알람, 알람이 없으면 기본 알람음)를 씁니다. 버튼 옆 줄에 현재 테스트 소리와 그 알람의 출력 방식(`소리`/`진동`/`둘 다`)이 표시됩니다. **v8.4 부터는 미리보기·10초 테스트 모두 가장 가까운 활성 알람의 출력 방식을 그대로 따릅니다**(`진동`이면 소리 없이 진동만, `소리`면 진동 없이 소리만). 알람이 하나도 없을 때만 전역 기본값(`기본 출력 방식`)을 씁니다.

| 버튼 | 하는 일 |
|---|---|
| **`알람 화면 미리보기 (바로 열기)`** | 지금 즉시 **실제 `AlarmActivity` 전체 화면**을 엽니다. 가장 가까운 활성 알람의 소리 · 그 알람의 출력 방식(v8.4: 소리 / 진동 / 둘 다) · 45초 페이드인 · **작은 `스누즈 (N분)` 알약 버튼** · **`밀어서 기상 완료 >>>` 슬라이드**가 실제 알람과 똑같이 보이고, 화면 상단에 **`[테스트] · 스누즈 누르면 10초 후 다시 울림`** 배지가 붙습니다. |
| **`알람 소리 테스트 (10초 후)`** | 10초 뒤 `AlarmReceiver`(ACTION_TEST_ALARM)가 터지면 **v8.1 부터는 `AlarmRingingService` 가 먼저 소리·진동·알림을 올리고** 같은 테스트 화면을 띄웁니다. **화면을 잠그거나 꺼 두고 기다리면 잠금화면·화면 꺼짐 상태에서도 정각에 소리·진동이 울리는지**와 잠금화면 전체 화면(fullScreenIntent) 표시를 함께 확인할 수 있습니다. |

테스트 화면에서:

- **`스누즈 (N분)`** → 실제 N분 스누즈를 잡지 않고, 소리를 끈 뒤 **`[테스트] · 스누즈됨 — N초 뒤 다시 울립니다` 카운트다운을 띄우고 10초 뒤 같은 화면에서 다시 울립니다**(`AlarmScheduler.TEST_SNOOZE_MS = 10_000`). 폰을 들고 화면이 켜진 상태(잠금 해제)여도 알림을 거치지 않고 바로 다시 울리도록 같은 `AlarmActivity` 안에서 처리합니다. 카운트다운 중에도 슬라이드가 다시 0으로 돌아가 바로 기상 완료할 수 있습니다.
- **`기상 완료`(슬라이드를 오른쪽으로 80% 이상 밀기)** → 소리·진동만 끄고 닫습니다. **실제 알람 예약·다음 알람 재예약·1회성 OFF·자동 이력 동기화·기상 검증은 전혀 건드리지 않습니다.**
- 자동으로 닫히지 않습니다(예전의 15초 자동 닫힘 제거).
- `알람 소리 테스트 (10초 후)`의 예약 알람은 `REQ_TEST` 요청 코드만 사용하므로 실제 감시·백업·스누즈 예약(`REQ_WAKE`/`REQ_BACKUP`/`REQ_SNOOZE`)과 겹치지 않습니다.

**진단**: `진단 · 테스트` 탭의 `6. 진단`에 있는 **`60초 폴링 테스트`** 버튼은 R10 연결과 가속도 폴링(실측 Hz · 샘플 수 · m/s²)을 확인하는 용도로 그대로 있습니다. v8.6 에서 **`RAW 스트림 10초 테스트`** (`btnRawStreamTest` · `tvRawStreamTestResult`)가 추가되었습니다 — R10에 연결해 `A1 04 04` 를 보내고 10초 동안 푸시된 `A1 0x03` 을 모아 **샘플 수 · σ3축 · 고유 수 · 평균 |a|** 와 `A1 0x03` 첫 2개 원본 hex, 그리고 `A1 01/02/03/05` 각각의 첫 원본 hex 를 보여 주고, 끝나면 재부팅 `08 01` 로 best-effort 정지합니다(실패 시 `알람` 탭의 빨간 충전 경고). ⚠ **2026-12-28 23:37 실기에서 이 테스트 뒤 R10이 GATT 147로 멈춰 충전기 리셋이 필요했습니다** — v8.7부터 RAW 스트림은 기본 OFF이고, 이 버튼은 `진단 · 테스트` 탭에만 있습니다.

---

## 8. 로그 화면 (v7)

**`알람` 탭** 맨 아래에 **짧은 1줄 현재 상태**(`대기 중` / `스마트 알람 감시 중 · 목표 06:25` / `스마트 알람 기준선 수집 중 · 목표 06:25` / `기상 완료 — R10 이력 동기화 중…` 등)가 있고, **`로그 보기`** 버튼은 **`진단 · 테스트` 탭** 맨 아래에 있습니다(v8.7).

`로그 보기`를 누르면 전용 **`LogActivity`**(어두운 테마)가 열립니다.

- 전체 로그 스크롤 뷰 — `BridgeLog` 버퍼(최대 **300줄**, 각 줄 `HH:mm:ss  메시지`)를 그대로 공유하며 열려 있는 동안 **실시간 갱신**됩니다.
- 맨 아래를 보고 있었으면 새 로그가 들어올 때 자동으로 맨 아래로 스크롤하고, 위로 올려 읽는 중이면 위치를 유지합니다.
- 버튼: **`맨 아래로`** · **`로그 복사`**(클립보드 복사 + 토스트) · **`로그 지우기`** · **`뒤로`**.
- 스마트 알람 감시 중에는 실측 텔레메트리(`[스마트 알람] 실측 7.2 Hz · 샘플 …개 · 최근 … m/s² · 배터리 …% · 심박 …bpm`)를 창 안 1분 · 창 전 5분 간격으로 남기고, v8.2 부터는 창 안 1분마다 `[스마트 알람] 가속도 진단: 샘플 … · 고유 … · |a| …~… (평균 …) · σ3축 … · σ|a| … · 최대 축변화 … m/s²` 한 줄을 더 남깁니다(창 전에는 10분마다 기존 기준선 줄과 함께).
- **v8.6 RAW 스트림 로그**: 창 시작에 `RAW 순서: 창 시작 심박 1회 측정 … → 정지 후 RAW 스트림 시작` → `심박(창 시작 1회): … bpm` → `RAW 스트림 시작 (A1 04 04) …` → `RAW 스트림 첫 샘플 수신 (9.8x m/s²) — 창 끝까지 연속 유지` → **30초마다** `RAW 스트림: 샘플 N개 · σ3축 … · 고유 … · 평균 … m/s² · 누적 N개` 가 남습니다. 실패하면 `RAW 스트림 시작 실패 … 남은 창은 단발 0xA1 0x03 폴링으로 계속합니다` / `RAW 스트림 시작 후 6초 동안 샘플이 오지 않음 — … 폴백` / `RAW 스트림 중 연결 끊김 — … 폴백`. 종료 시에는 `RAW 스트림 정지 시도 — 실패하면 링이 충전 전까지 BLE 불통일 수 있음` → `RAW 스트림 정지(재부팅 08 01) 전송 완료` (또는 `전송 실패 …`). 자동 동기화가 연결에 실패하면 `링이 RAW 스트림으로 멈췄을 수 있습니다 — 충전기에 잠깐 올렸다 떼면 리셋됩니다. 그 뒤 '링 이력 동기화'를 눌러 다시 동기화하세요` 가 남고 메인 화면 빨간 경고(`tvRawWedgeNotice`)가 표시됩니다.

---

## 9. 헬스 데이터 · Health Connect · 링 저장 이력 동기화

### 9-1. R10에서 실제로 읽는 것 / 읽지 않는 것

| 항목 | R10 명령(배선) | 앱 | Health Connect | 근거(공개 저장소·문서) |
|---|---|---|---|---|
| 배터리 % + 충전 중 | `0x03` → `[0x03, %, 충전]` | ✅ | — | tahnok `battery.py`, ha-colmi-ble `battery.py` |
| 실시간 심박 | `0x69` type `0x01` action `0x01` → `[0x69, 0x01, err, bpm]`(이 펌웨어는 byte[3] 이 항상 0), 정지 `0x6A 0x01 0 0` + **1초마다 `0x1E 0x03` 조회 → 링은 `0x9E`(=`0x1E|0x80`) 로 답하고 byte[1] 이 BPM**(0xEE=웜업 중), v8.5 | ✅ | `HeartRateRecord` | tahnok `real_time.py`(R10 호환), ha-colmi-ble, ring-stats `colmi.py`, Puxtril ID 30, openring `realTimeHr.ts`("byte[3] BPM 항상 0, 0x1E byte[1] BPM"), lukr-99 ring-set `RingBle.kt`(`CMD_HR_POLL_RSP = 0x9E`, 1초 keepalive, 0xEE 웜업) |
| 실시간 SpO2 | `0x69` type `0x03` — 시작 바이트는 QRing 방식 `0x25` 먼저, 12초 무응답이면 tahnok 방식 `0x01` 재시도 | ✅ | `OxygenSaturationRecord` | tahnok `real_time.py`, ha-colmi-ble `real_time.py`(`0x25`), ring-stats |
| 오늘 걸음(15분 구간) | `0x43 [00 0F 00 5F 01]` → 여러 패킷(BCD 일자·timeIndex·걸음·칼로리·거리) | ✅ | `StepsRecord` (15분 구간, upsert) | tahnok `steps.py`, ha-colmi-ble `steps.py` |
| 수면(단계 포함) | Big Data `0xBC` type `0x27` | ✅ (이력 동기화) | `SleepSessionRecord` (단계 포함, upsert) | ha-colmi-ble · Gadgetbridge · 실기 확인(QRing 01:49~10:27 일치) |
| 체온 | Big Data `0xBC` type `0x25` | ✅ (이력 동기화) | `BodyTemperatureRecord` (손가락, upsert) | R09 실측 · Gadgetbridge |
| SpO2 이력 | Big Data `0xBC` type `0x2A` | ✅ (이력 동기화) | `OxygenSaturationRecord` (upsert) | R09 실측 |
| HRV 이력 | `0x39` + `<daysAgo LE32>` | ✅ (이력 동기화) | `HeartRateVariabilityRmssdRecord` (upsert) | tahnok / ha-colmi-ble |
| 심박 이력 | `0x15` + `<로컬자정 epoch LE32>` | ✅ (이력 동기화) | `HeartRateRecord` (하루치 시리즈, upsert) | tahnok / Gadgetbridge |
| 스트레스 | `0x69` type `8` / `0x37` | ❌ | — | R09 실측만 있음(R10 미검증), 기록할 레코드 없음 |
| 혈압·혈당·ECG·피로도·건강검진 | `0x69` type 2/4/5/7/9 | ❌ | — | ring-stats 실측 결과 "계산값/HR 복사"로 판명 |
| 연속 RAW 스트림 | `0xA1 0x04 0x04` 시작 → `A1 01/02/03/05` 1 Hz 푸시(`A1 03` 을 가속도로 사용) · 정지 `08 01` 재부팅(v8.6 도입 → **v8.7 기본 OFF** · `진단 · 테스트` 탭 토글) | ✅ 실험적 | — | ha-colmi-ble `motion.py` `get_raw_start_packet` · `testdata/r10-variant-orviwan.jsonl` (`start_frame a10404…a9`) · R10 웨지 필드보고 2026-12-13 · `reboot.py` `08 01` · ha-colmi-ble `api.py` `_confirm_motion_stopped` |
| 시간제한 RAW 스트림 | `0x69` type 13 | ❌ | — | R10/R11/R12 ~15초에 1패킷(ha-colmi-ble 2026-12-10) |
| 심박 로그 설정 | `0x16` 읽기 `16 01` → `16 01 <켜짐1/꺼짐2> <간격 분> <extra>` · 쓰기 `16 02 <1/2> <간격> <extra 4B echo>` (v8.6 · **v8.9: 이력 동기화마다 선택 간격 `5`/`10`/`30`분 또는 `링 값 유지` 로 read-modify-write**) | ✅ (이력 동기화마다 확인 · 원하는 간격과 다르면 쓰기 · 이미 같으면 생략) | — | ha-colmi-ble `hr_settings.py` · `switch.py` `ColmiRingHrMonitoringSwitch` (“켜짐 바이트가 꺼짐이면 0x15가 늘 no data”) · openring `hrSettings.ts` · tahnok `hr_settings.py` |

### 9-2. 언제, 얼마나 읽나

- **스마트 알람 감시 중** — **v8.7 기본값(RAW 스트림 OFF)** 에서는 기존 `0xA1 0x03` 단발 폴링 + `0x69` 심박(창 안 2분 주기 · `심박수도 같이 보기` 체크 시)으로 동작합니다. RAW 스트림은 `진단 · 테스트` 탭에서 사용자가 직접 켰을 때만 창 안에서 씁니다.
  - **창 시작 (RAW ON · 체크박스 `심박수도 같이 보기` ON)**: 연결 직후 배터리 `0x03` 1회 → **`0x69` 심박 1회(최대 35초)** → `0x6A` 정지 확인 → **800 ms 대기** → `A1 04 04` → **창 끝까지 RAW 스트림 연속 수신** (`A1 0x03` 을 `EpochAccumulator` 3축 σ 로 넣어 30초 구간 `M`·점수 계산, 30초마다 `RAW 스트림: …` 로그). 스트림 중에는 다른 명령(`0x03`·`0x43`·`0x69`·`0x69` type 3)을 보내지 않습니다(링은 한 번에 하나의 센서 세션).
  - **창 시작 (RAW ON · 체크박스 OFF)**: 바로 `A1 04 04` 만 켜고 스트림 (`0x69` 세션 없음).
  - **RAW OFF (v8.7 기본 · v8.5 동작)**: 기존 가속도(`0xA1 0x03`) 폴링 사이에 **한 번에 하나씩** 실행합니다.
    - 연결 직후(2초 뒤 1회, 그 뒤 10분마다 · 재연결 세션마다 다시): 배터리 `0x03` — **캐시된 값이 아니라 매번 링에 새로 묻습니다**(`BridgeLog.ringBattery` 는 마지막으로 읽은 값 표시). 심박(실시간, 스마트 알람 모드 v8.5: **최대 35초 × 1회** — 웜업 ~25초를 넘기려고 20초×2회에서 변경 · 값이 없으면 다음 2분 주기에 다시)
    - 그 뒤: 배터리(토글 ON 시) · 심박 **창 안 2분(체크박스 `심박수도 같이 보기` ON일 때만) · 창 전 5분** 간격 (밤새 연결 모드에서 기준선용)
  - **폴백**: RAW 시작 쓰기 실패 · `A1 04 04` 뒤 6초간 첫 샘플 없음 · 스트림이 30초간 조용함 · 연결 끊김 → 남은 창은 자동으로 위 단발 폴링으로 돌아갑니다(알람은 계속). 이 창에서는 RAW 를 다시 시도하지 않고 `0x69` 스케줄도 다시 켜지 않습니다(링 웨지 방지).
  - 심박 측정 중에는 가속도 폴링을 잠깐 멈추고, 링 LED가 켜집니다. 측정 후에는 항상 `0x6A` 정지 패킷을 보냅니다. 값이 빈 시도는 `심박: 값 없음 — 응답 없음/유효한 값 없음 · 패킷 0x69 N(값0 N·유효값 N·오류 N) · 0x1E/0x9E N(값0 N·유효값 N·웜업 N · 회신 <hex>) · 0x6A N · 기타 N [<hex>] · 첫 69 01 …` 처럼 링이 실제로 보낸 패킷 요약을 남깁니다(v8.5: `0x9E` 회신·`0xEE` 웜업·기타 패킷 원본 hex 포함).
  - `0xA1 0x03` 폴링 응답은 연결마다 첫 2개 원본 hex 를 로그(`0xA1 0x03 원본 응답: …`)에 남기고, 30개 이상이 고유 1개면 `0xA1 0x03 응답이 고정값 — …` 경고를 한 번 남깁니다. `6. 진단` 의 **`빠른 원시 진단 (가속도 8초 + 심박 35초)`** 버튼은 같은 확인을 설치 직후 바로 해 볼 수 있습니다.
- **유휴 중** — `3. 배터리 · 헬스 데이터`의 **“지금 R10에서 배터리 · 헬스 읽기 (1회)”** 버튼을 누르면 R10에 연결해(유휴 링 20~40초) 켜 둔 항목을 한 번씩 읽고 화면·Health Connect에 반영합니다. 다시 누르면 취소.
- **수동 이력 동기화** — **“링 이력 동기화 (수면 · HRV · 체온 · SpO2 · 심박)”** 버튼(감시·테스트 중이 아닐 때만, 약 40~60초). 수면 → 체온 → SpO2 이력 → HRV → 심박 이력 순서로 읽습니다. v8.9부터는 **심박 이력(`0x15`)을 읽기 전에 `0x16` 심박 로그 간격을 선택값으로 맞춥니다**(read-modify-write → 재조회 로그, 실패해도 나머지 이력은 계속).
- **기상 완료 시 자동 이력 동기화** — 실제 알람의 `기상 완료` → 위 이력 + 오늘 걸음(0x43)을 한 번에 자동 동기화(전체 90초 제한, 항목별 스위치 존중). 같은 `HistorySync.run` 을 쓰므로 자동 동기화에서도 `0x16` 간격이 반영됩니다. 테스트 화면의 `기상 완료`는 실행하지 않습니다.
- 결과는 **로그 화면**에 한국어 한 줄씩 남습니다: `배터리: 78% (사용 중)`, `심박: 61/62/63 bpm → 63 bpm`, `SpO2: 97/97/98% → 중앙값 97%`, `걸음: 오늘 3,214걸음 …`, `→ Health Connect 기록: …` 등.

### 9-3. Health Connect → 삼성 헬스 설정 순서

1. **Android 14 이상**: Health Connect가 설정에 내장(설정 → 보안 및 개인정보 → 개인정보 관리 컨트롤 → Health Connect). **Android 13 이하**: Play 스토어에서 “Health Connect” 앱을 설치.
2. **삼성 헬스 앱** → 설정(⚙) → **Health Connect**(헬스 커넥트) → 삼성 헬스가 Health Connect와 연동되도록 켜 주고, “데이터 액세스”에서 이 앱(`콜미 R10 스마트 알람`)이 쓰는 심박·산소포화도·걸음·수면·HRV·체온을 받도록 허용합니다. (삼성 헬스 설정의 개인정보 → 건강 및 웰니스 관련 민감정보 처리 동의도 켜져 있어야 수면이 표시됩니다.)
3. **이 앱** → `3. 배터리 · 헬스 데이터`의 **“Health Connect 권한 요청 (심박 · SpO2 · 걸음 · 수면 · HRV · 체온)”** 버튼 → 권한 화면에서 6개 항목 모두 “허용”.
   - 상태 줄이 `Health Connect: 사용 가능 · 권한 6/6 · 기록 누적: …` 으로 바뀌면 성공.
4. **“지금 R10에서 배터리 · 헬스 읽기 (1회)”** 를 눌러 실제 값이 Health Connect에 기록되게 합니다 (가짜 테스트 값을 쓰지 않습니다).

### 9-4. 이력 동기화 세부

- **Big Data 채널**: 서비스 `DE5BF728-D711-4E47-AF26-65E3012A5DC7` · write `DE5BF72A…` · notify `DE5BF729…`. 프레임 `BC <type> <len LE16> <crc16 LE16> <payload>` (CRC-16/MODBUS, poly `0xA001`, init `0xFFFF`, payload 에만 계산).
- **범위 검증(통과한 값만 기록)**: 심박 25~250 bpm, SpO2 70~100%, 체온 30~42°C, HRV 1~200 ms, 수면은 세션 15분~24시간 · 단계 비어있지 않음 · 단계 겹침 없음/세션 안, 미래 시각·30일보다 오래된 수면은 제외, `daysAgo ≤ 14` 만 신뢰.
- **중복 방지**: 이력 레코드는 모두 `clientRecordId` 를 붙여 다시 동기화하면 Health Connect 가 덮어씁니다(upsert). 예: `colmi-r10-sleep-20261225-0149`, `colmi-r10-hrv-20261225-<slot>`, `colmi-r10-temp-20261225-<slot>`, `colmi-r10-spo2-history-20261225-<hour>`, `colmi-r10-hr-history-20261225`.
- **걸음 칼로리**: 새 규격(헤더 `packet[3]==1`)은 ×10 값이 소칼로리(cal)라 화면·로그에 `/1000` kcal 로 표시합니다(`41,110` → `41.1 kcal`).
- **v8.9 심박 로그 간격 (`0x16`)**: 선택지 `5분` / `10분` / `30분` / `링 값 유지` · 기본 **5분** · 저장 키 `hr_log_interval_choice`(없거나 허용값 밖이면 5분). `심박 이력` 토글이 켜져 있을 때 수동·자동 이력 동기화가 `0x15` 조회 전에 `0x16` 을 읽어(read `16 01`) `HrLogIntervalPolicy.plan()` 으로 판정합니다 — 꺼짐·간격 불일치면 `enabled=true` + 원하는 간격(또는 `링 값 유지`+꺼짐이면 v8.6 처럼 `hrLogEnableInterval`: 읽은 간격이 5~255면 그대로, 아니면 10분)으로 쓰고(`16 02 01 <간격> <extra 4B echo>`), 350ms 뒤 재조회해 `0x16 심박 간격: 30분 → 5분 반영 확인` / 불일치 `… — 링이 반영하지 않았습니다` / `… 재조회 응답 없음` 을 남깁니다. 이미 켜짐+같은 간격이면 `… 원하는 값이라 쓰기 생략`, `링 값 유지`+켜짐이면 `… 그대로 둠 (쓰기 생략)`. 응답 없음·쓰기 실패·예외는 로그만 남기고 나머지 동기화를 막지 않습니다. `0x15` 가 0xFF면 이번 동기화의 최종 `0x16` 상태를 한 줄 안내합니다(`HrLogIntervalPolicy.statusAfterNoData`).
- **로그**: 모든 이력 조회는 요청 hex·첫 응답 조각/패킷 hex·프레임 길이·CRC 불량 수·세션/값 개수·Health Connect 기록 줄을 남깁니다. 링 펌웨어가 조금 달라 값이 안 읽히면 로그 화면의 `로그 복사`로 hex 를 보내 조정할 수 있습니다.

---

## 10. 자주 겪는 문제

| 증상 | 확인할 것 |
|---|---|
| 스캔 목록이 비어 있음 | R10은 광고를 거의 안 합니다. QRing 앱/폰 블루투스 설정에서 MAC을 확인해 직접 입력하세요. 블루투스·위치(구버전)가 켜져 있는지, 권한이 허용됐는지 확인 |
| "연결 실패" / 타임아웃 | QRing 앱 강제 종료. R10을 충전기에 잠깐 올렸다 떼어 리셋. 블루투스 껐다 켜기. 유휴 링은 20~40초 걸리는 게 정상 |
| 20~40초마다 "재연결" 로그 | R10의 알려진 특성입니다. 자동 재연결(1.5초→최대 15초 backoff)로 창이 끝날 때까지 계속합니다 |
| 밤에 알람이 안 울림 / 감시가 시작 안 됨 | 배터리 최적화 예외(5절 2번) + 제조사 배터리 절약 해제, 알림 권한 허용, `정확한 알람 · 전체 화면 권한 확인`의 ⚠ 경고 확인 |
| **잠금·화면 꺼짐 상태에서 알람이 안 울리고 잠금 해제 후에야 울림** | v8.1 에서 고침(모든 발동 경로가 `AlarmRingingService` 포그라운드 서비스를 거침). v8.1 을 설치했는지(`versionName 8.1`) 확인하고, `알람 소리 테스트 (10초 후)`를 **화면을 잠그거나 꺼 둔 채로** 실행해 점검하세요. 알람 섹션의 빨간 ⚠ `전체 화면 알림` 경고와 알림 권한도 확인 |
| 잠금화면에 알람 화면이 안 뜸 | Android 14+ **전체 화면 알림** 권한이 꺼져 있을 수 있습니다 — 메인 화면의 빨간 ⚠ 경고를 보고 **`전체 화면 알림 허용하기`** 버튼(또는 `정확한 알람 · 전체 화면 권한 확인` → 설정 열기)을 누르세요. 소리·진동은 이 권한 없이도 정각에 울립니다 |
| 테스트 버튼이 "스마트 알람 감시 중에는…" | R10 연결은 1개만 가능합니다. 감시가 끝난 뒤 누르세요 |
| 테스트 · 진단 버튼이 안 보임 | v8.7부터 테스트·진단·실험적 기능은 메인 화면 위 **`진단 · 테스트`** 탭에 모여 있습니다. 기본 탭은 **`알람`**(홈)입니다 |
| 알람 소리가 안 남 | 알람 소리 선택에서 다른 소리(시스템 알람음)로 바꿔 미리보기로 확인. 무음 모드에서도 `USAGE_ALARM` 스트림으로 재생됩니다 |
| `배터리: 응답 없음` | 0x03 응답이 2.5초 안에 안 옴. 링크가 바쁘거나 링이 절전 상태 — 다시 시도하세요 |
| `심박: 값 없음` | 링을 손가락에 끼우고 손을 움직이지 말고 1~2분 뒤 재시도. 측정 중 LED가 켜지지 않으면 QRing 앱과 동시 연결 중인지 확인. v8.5 스마트 알람 모드는 최대 35초 × 1회 시도(웜업 ~25초)하고 `패킷 …` 요약을 남깁니다 — `수신 패킷 없음`이면 링이 시작 패킷에 응답하지 않은 것, `0x69 3(값0 3…)`이면 링은 받았지만 시간 안에 PPG 값이 안 나온 것, `0x1E/0x9E N(값0 …·유효값 …·웜업 … · 회신 9e …)` 가 전부 `웜업`(0xEE)이면 35초로도 부족하다는 뜻, `마지막 오류 N`이면 링 오류 코드. 한 번만 빨리 확인하려면 `6. 진단` → `빠른 원시 진단 (가속도 8초 + 심박 35초)` |
| `SpO2: 값 없음` | SpO2는 0x25로 12초간 무응답이면 0x01로 한 번 더 시도합니다. 둘 다 안 되면 로그의 `링 오류 …` 문구와 v8.2 `패킷 …` 요약 확인 |
| Health Connect `사용 불가` | Android 13 이하면 Play 스토어에서 Health Connect 앱 설치. Android 14 이상은 설정 → Health Connect 사용 설정을 확인 |
| Health Connect 권한 `0/6` | “Health Connect 권한 요청” 버튼 → 6개 항목 허용. 거절했으면 Health Connect 앱 → 앱 권한에서 다시 허용 |
| 이력 동기화에서 `Big Data 서비스(de5bf728…) 없음` | 이 R10 펌웨어에 Big Data 서비스가 없는 경우입니다. HRV·심박 이력은 계속 시도합니다 |
| 삼성 헬스에 안 보임 | 삼성 헬스 → 설정 → Health Connect 연동 및 데이터 액세스 + 민감정보 처리 동의 확인 |
| 걸음이 화면에 안 옴 | 링 시계가 오늘과 다른 날짜로 되어 있으면 화면·기록에서 제외됩니다 (로그에 `링 날짜(…)가 오늘(…)과 달라 …`). QRing 앱을 한 번 열어 링 시계를 동기화하세요 |
| **기상 후 링이 반응하지 않음 (RAW 스트림 사용 밤)** | v8.6 RAW 스트림은 R10 이 정지 시 웨지될 수 있어 재부팅 `08 01` 로 best-effort 정지합니다. 그래도 안 붙으면 **충전기에 잠깐 올렸다 떼면 리셋**됩니다. 그 뒤 `링 이력 동기화` 를 눌러 다시 동기화하세요(로그·`알람` 탭 빨간 경고·알람 화면 문구가 안내). v8.7부터 RAW 스트림은 기본 OFF이고, `RAW 스트림 10초 테스트` 는 `진단 · 테스트` 탭에 있습니다 |
| `RAW 스트림 시작 후 6초 동안 샘플이 오지 않음` / `RAW 스트림 중 연결 끊김` | 자동으로 남은 창을 단발 `0xA1 0x03` 폴링으로 폴백합니다(알람은 계속). RAW 스트림을 끄려면 `진단 · 테스트` 탭의 `실험적: RAW 스트림 (실시간 움직임) 사용` 토글 OFF (v8.7 기본 OFF) |
| `심박 이력: 기록 없음 (링이 빈 응답 0xFF)` | v8.9부터는 동기화마다 `0x16` 심박 로그 설정을 선택한 간격(`밤사이 심박 기록 간격 (0x16)` · 기본 5분)으로 맞춥니다: 꺼져 있거나 간격이 다르면 쓰기 → 재조회 로그(`0x16 심박 간격: 30분 → 5분 반영 확인` 또는 `… 링이 반영하지 않았습니다`) — 오늘 밤부터 저장되고 다음 동기화부터 `0x15` 에 값이 들어옵니다(지난 밤은 소급 저장 안 됨). `0x16 응답 없음` 이면 이 펌웨어가 설정 명령에 답하지 않는 것. 수동 `지금 읽기` 가 심박을 잘 받는 것은 실시간 `0x69` 측정이고, `0x15` 심박 이력과는 다른 명령입니다 |

---

## 11. 프로젝트 구조

```
colmi-r10-sleep-bridge/
├─ .github/workflows/build-apk.yml      # GitHub Actions: gradle test assembleDebug → app-debug.apk artifact (v1 이후 무변경)
├─ settings.gradle.kts / build.gradle.kts / gradle.properties
├─ app/build.gradle.kts                 # AGP 8.7.3 · Kotlin 2.0.21 · compileSdk 35 · minSdk 26 · JDK 17 · versionCode 18 / 8.9
└─ app/src/
   ├─ main/AndroidManifest.xml          # 권한 · health.WRITE_* · <queries healthdata> · MainActivity/AlarmActivity/LogActivity · AlarmReceiver · FGS connectedDevice + mediaPlayback(AlarmRingingService) · showOnLockScreen
   ├─ main/java/com/colmir10/sleepbridge/
   │  ├─ ColmiProtocol.kt              # UUID · 16바이트 패킷/체크섬 · 0xA1 0x03 요청/파싱 · v8.6 RAW 스트림 시작 A1 04 04 · 재부팅 08 01 · (참고용) A1 02 정지 (순수 Kotlin)
   │  ├─ ColmiHealthProtocol.kt        # 배터리 0x03 · 0x69/0x6A/0x1E(→ 0x9E 회신) · 0x43 걸음 요청/파서 · v8.2 RealtimeFrameTrace(패킷 요약) · v8.5 0x9E 회신·0xEE 웜업·기타 원본 hex · v8.6 0x16 심박 로그 설정 파싱/쓰기 (순수 Kotlin)
   │  ├─ RawStreamPolicy.kt            # v8.6: 창 안 움직임 방식(HR_THEN_RAW / RAW_ONLY / POLL_ONLY) · 단계 순서(HR 먼저 → RAW → 스트림 · RAW 중 0x69 금지) · 폴백·타임아웃 · 10초 테스트 정책 · 기본값/키 · RAW 로그 문구 (순수 Kotlin) · v8.7: RAW 기본 OFF(false)
   │  ├─ MainTab.kt                    # v8.7: 메인 2탭 enum(MainTab: ALARM `알람` / DIAGNOSTICS `진단 · 테스트`) + MainTabPolicy(기본 탭·위치↔탭·범위 밖→알람·저장 이름 복원·showsDiagnostics·stateName) (순수 Kotlin)
   │  ├─ HrLogIntervalPolicy.kt        # v8.9: 밤사이 0x16 심박 로그 간격 선택지 enum(HrLogIntervalChoice: FIVE 5분 / TEN 10분 / THIRTY 30분 / KEEP 링 값 유지 · 기본 FIVE) + HrLogIntervalPolicy(plan 쓰기 필요 판정 · applied/mismatch/실패/상태 문구 · dailySamples · 라벨/안내 문구) (순수 Kotlin)
   │  ├─ AccelResponseTrace.kt          # v8.5: 0xA1 패킷 추적 — 첫 2개 0xA1 0x03 원본 hex · 고유 축값 수(1=고정) · 다른 subtype(0x01/0x02/0x05) 원본 hex (순수 Kotlin)
   │  ├─ ColmiHistoryProtocol.kt       # Big Data 0xBC 프레임·CRC16/MODBUS·재조립 · 수면 0x27/체온 0x25/SpO2 0x2A · HRV 0x39 · 심박 0x15 파서 (순수 Kotlin)
   │  ├─ ColmiBleClient.kt             # GATT 연결(45초) · notify 구독 · pollOnce() · 헬스 · Big Data 채널 + readBigData/readHrvHistory/readHrHistory · v8.5 accelTrace · 0x9E 회신 · HrQueryPolicy 조회 · v8.6 startRawStream/awaitAccelSample/stopRawStreamBestEffort(재부팅 08 01) · rawStreamActive 하드 가드 · 0x16 readHrLogSettings/writeHrLogSettings
   │  ├─ HistorySync.kt                # 이력 동기화 오케스트레이션(순차 조회·hex 로그·범위 검증 → Health Connect) · v8.6 0x15가 0xFF면 0x16 심박 로그 설정 확인·켜기 → v8.9 심박 이력 조회 전에 0x16 간격 선택값 적용(applyHrLogInterval: read-modify-write · 재조회 확인 로그 · 실패해도 계속)
   │  ├─ AutoSyncPolicy.kt             # 자동 이력 동기화 판단 정책(15분 · 5분 쿨다운 · 90초 제한) (순수 Kotlin)
   │  ├─ NotificationStatus.kt         # v5.1: 알림 최소 문구(일시정지/대기 중/준비 중/동작 중 + 배터리 %) · 중복 게시 판단 (순수 Kotlin)
   │  ├─ SmartAlarmEngine.kt           # v6: 스마트 알람 점수 엔진(M · ΔHR · 교호작용 · 지속/억제 · 민감도 프리셋) + 30초 EpochAccumulator · v8.2: 3축 벡터 σ 활동도 + 가속도 진단 줄 · v8.8: 지속 판정 슬라이딩 창(최근 4구간 ≈ 2분, PERSISTENCE_WINDOW_EPOCHS · recentHits/recentEvaluations) (순수 Kotlin)
   │  ├─ HrMeasurePolicy.kt            # v8.2 → v8.5: 스마트 알람 심박 35초 · 1회 시도 정책 + HrQueryPolicy(0x1E→0x9E 조회 1초 간격·필요 개수까지 계속) (순수 Kotlin)
   │  ├─ AlarmItem.kt                  # v8: 다중 알람 항목(AlarmItem) · 저장 코덱(AlarmItemCodec — v8.4: v2 13필드 + v1 12필드 호환) · v6/v7 마이그레이션(AlarmMigration) · 다음 알람 선택/예약 계산(AlarmPlanMath) · v8.4: 알람별 outputMode(null=이전 알람 → 전역 폴백) · effectiveOutputMode · outputBadge · v8.8: 기상 창 5~60분(WINDOW_OPTIONS 5분 간격 · sanitizeWindowMinutes · windowChoicesFor · windowNoteText) (순수 Kotlin)
   │  ├─ AlarmOutputMode.kt           # v8.3 → v8.4: 알람 출력 방식 — 소리(SOUND_ONLY) / 진동(VIBRATE_ONLY) / 둘 다(SOUND_AND_VIBRATE, 기본) · shouldPlaySound/shouldVibrate · 저장값 파싱 · v8.4: parseOrNull(알람별 저장용) · effectiveFor(알람별 값 → 없으면 전역 기본값) (순수 Kotlin)
   │  ├─ SmartAlarmSchedule.kt         # v6: 단일 알람 시절의 다음 목표 시각(매일/평일/주말/요일 개별 · 자정 넘김) · 기상 창 · 밤새 연결 시작 · 진행률 (순수 Kotlin · 마이그레이션·기존 테스트용 유지)
   │  ├─ SmartAlarmVerifier.kt         # v6: 알람 시각 0x27 수면 단계 대조 · 민감도 조언 · 요약/저장용 인코딩 (순수 Kotlin)
   │  ├─ AlarmScheduler.kt             # v6/v8: AlarmManager.setAlarmClock 예약/취소(켜진 알람 중 가장 가까운 1건 · 알람 ID 동봉 · 백업 · 스누즈 · 테스트 10초 · TEST_SNOOZE_MS) · 권한 확인 · v8.1 setAndAllowWhileIdle 폴백
   │  ├─ AlarmReceiver.kt              # v6/v8/v8.1: 예약 수신(goAsync) → 스마트 감시 시작 / 백업·스누즈·테스트는 AlarmRingingService 로 / 알림 액션(ACTION_NOTIF_DISMISS·SNOOZE) → AlarmActions / 부팅 후 재예약
   │  ├─ AlarmRingingService.kt        # v8.1: 알람 울림 전용 포그라운드 서비스(mediaPlayback) · AlarmRingRequest(세션 키) · WakeLock(부분 + 화면 깨우기 8초) · 폴백 · v8.4: resolveAlarmFrom(순수)으로 그 알람 항목·outputMode 해석 · 로그에 알람 라벨 포함
   │  ├─ AlarmActions.kt               # v8.1: 기상 완료/스누즈 공통 처리(슬라이드·버튼·알림 액션) · 중복 탭 가드
   │  ├─ AlarmNotifier.kt              # v6/v8/v8.1: IMPORTANCE_HIGH + fullScreenIntent + 스누즈/기상 완료 액션 알림 · 새 채널 smart_alarm_fullscreen_v2(DND 우회 · VISIBILITY_PUBLIC) · 폴백 show()
   │  ├─ AlarmRinger.kt                # v6: 선택한 알람 소리(USAGE_ALARM) 45초 페이드인 + 약→강 진동 · 기본 알람음/알림음 폴백 · v8.3: AlarmOutputMode(소리만/진동만/둘 다) · 진동 USAGE_ALARM(VibrationAttributes API 33+ / AudioAttributes API 28~32)
   │  ├─ SlideToDismissView.kt         # v8: 밀어서 기상 완료 커스텀 뷰(80% 임계 · 진동 피드백 · 탄성 복귀 · 문구 페이드 · 접근성) (순수 Android View)
   │  ├─ AlarmActivity.kt              # v6/v7/v8/v8.1/v8.4: 잠금화면 전체 화면 알람 · 알람별 스누즈/소리/출력 방식/라벨 · 1회성 OFF · 슬라이드 기상 완료 + 작은 스누즈 알약 · v7 테스트 모드 · v8.1 소리는 서비스가 담당(requestDismissKeyguard 제거) · v8.4 울리는 알람의 outputMode 표시
   │  ├─ LogActivity.kt                # v7: 전체 로그 화면(실시간 갱신 · 자동 하단 스크롤 · 맨 아래로 · 로그 복사 · 로그 지우기 · 뒤로)
   │  ├─ RingPoller.kt                 # 0xA1 0x03 단발 폴링 루프 · 10회 무응답/드롭 시 backoff 재연결 · 헬스 조회 스케줄 · v6: 심박 주기/최대 시간 지정 · v8.2: 심박 최대 시도 횟수/재시도 간격 · v8.5: 첫 2개 A1 0x03 원본 hex · 고정값 경고 · 30초 줄에 A1 고유 수 · v8.6: 창 안 RAW 스트림(HR 먼저 → 800ms → A1 04 04 → 연속 유지 · 30초 진단 · 폴백 · 종료 best-effort 정지)
   │  ├─ MotionAggregator.kt           # 가속도 10초 구간 최댓값 → 배치(120초=12개) (순수 Kotlin · v7부터 서비스에서는 미사용, 테스트 유지)
   │  ├─ WakeWindow.kt                 # 기상 창 판단 · 알람 시각 보정 (순수 Kotlin · 테스트 유지)
   │  ├─ HealthState.kt                # 화면 상태 데이터 클래스 · HealthToggles · HistoryToggles · HealthSchedule
   │  ├─ HealthMapping.kt              # 값 검증/중앙값 · 걸음 kcal · 수면/HRV/체온/SpO2 이력/심박 이력 plan (순수 Kotlin)
   │  ├─ HealthConnectRecords.kt       # plan → 6종 Health Connect 레코드 (순수 Kotlin)
   │  ├─ HealthConnectWriter.kt        # 6종 쓰기 권한 확인 · insertRecords · 실패/권한 부족 매번 로그
   │  ├─ HealthPipeline.kt             # 읽기 → 화면 상태 + Health Connect 공통 파이프라인 · v8.6 RAW 스트림 실행 중 0x69 심박/SpO2 건너뜀 가드
   │  ├─ PermissionsRationaleActivity.kt # Health Connect 권한 안내 화면
   │  ├─ BridgeForegroundService.kt    # v7: 포그라운드 서비스(connectedDevice) — 스마트 알람 감시 + 기상 완료 자동 이력 동기화/기상 검증만 남김 · v8.6 RAW 스트림 연결(창 안만 · 심박 1회 → RAW) · 자동 동기화 먼저 → RAW 정지(08 01) · 멈춤 경고/플래그
   │  ├─ BridgePrefs.kt                # SharedPreferences (헬스·이력 토글 · HC 누적 횟수 · 자동 동기화 · v8 다중 알람 목록(AlarmItemCodec) · v8.3→v8.4 alarmOutputMode · v8.6→v8.7 rawStreamEnabled(기본 OFF)/hrWithRaw(기본 ON)/rawStreamMayBeRunning/rawWedgeNotice · v8.9 hrLogIntervalChoice(키 hr_log_interval_choice, 기본 5분) · 대기 트리거 · 검증 기록)
   │  ├─ BridgeLog.kt                  # 상태/로그 StateFlow (최대 300줄 · clear() · 배터리·심박·SpO2·걸음·HC 횟수 · 최근 기상 검증)
   │  └─ MainActivity.kt               # 한국어 UI (권한 · 스캔 · 헬스 · 이력 동기화 · v8 다중 알람 카드/편집 다이얼로그 · v8.4 알람 카드 출력 배지·편집 다이얼로그 출력 방식 라디오 · v8.5 빠른 원시 진단(가속도 8초 + 심박 35초) · v8.6 RAW 스트림 토글/심박 체크박스·RAW 10초 테스트·멈춤 경고 · 알람 화면/소리 테스트 · 진단 · 1줄 상태 + 로그 보기 · v8.7 메인 2탭 분리(TabLayout `알람` / `진단 · 테스트`, 컨테이너 visibility 전환, 탭 상태 복원) · v8.8 편집 다이얼로그 기상 창 길이 Spinner(5~60분) + 창 안내 줄 · v8.9 밤사이 심박 기록 간격 Spinner(5분/10분/30분/링 값 유지 · 기본 5분) + 안내 줄)
   ├─ main/res/                        # layout/activity_main.xml · activity_alarm.xml · activity_log.xml · item_alarm_card.xml · dialog_alarm_edit.xml · drawable(bg_alarm_card·bg_alarm_mode_badge·아이콘) · values/strings·themes
   └─ test/java/com/colmir10/sleepbridge/
      ├─ ProtocolAndAggregatorTest.kt  # 가속도·체크섬·집계·기상 창 (26)
      ├─ ColmiHealthProtocolTest.kt    # 배터리 · 0x69/0x6A/0x1E(→ 0x9E 회신·0xEE 웜업) · 0x43 걸음 패킷/파서 (21)
      ├─ ColmiHistoryProtocolTest.kt   # CRC16/MODBUS · 재조립 · 수면/체온/SpO2/HRV/심박 파서 (23)
      ├─ HealthMappingTest.kt          # 값 필터/중앙값 · 걸음 kcal 수정 · 이력 plan · 6종 HC 레코드/권한 (25)
      ├─ AutoSyncPolicyTest.kt         # 자동 동기화 판단(15분 경계 · 설정 OFF · 5분 쿨다운 · 시계 이상) (14)
      ├─ NotificationStatusTest.kt     # 알림 최소 문구(4상태 × 배터리/충전/null) · 실측값 미포함 · 중복 게시 억제 (22)
      ├─ SmartAlarmEngineTest.kt       # 점수식 · 교호작용 · 지속/억제 · 민감도 프리셋 · 창 진행률 완화 · 기준선 · EpochAccumulator · v8.8 슬라이딩 창 문구/필드 (31)
      ├─ SmartAlarmScheduleTest.kt     # (v6 단일 알람) 다음 목표 시각 · 기상 창 · 진행률 · 밤새 연결 시작 (25)
      ├─ SmartAlarmVerifierTest.kt     # 0x27 수면 단계 경계 매칭 · 요약 문구 · 민감도 조언 · 인코딩 왕복 (19)
      ├─ BridgeLogTest.kt              # v7: 로그 버퍼 300줄 제한 · 타임스탬프 접두어 · clear() · setStatus() (4)
      ├─ AlarmItemTest.kt              # v8: 요일 요약(매일/평일/주말/월·수·금/1회성) · 카드 문구 · 코덱 왕복/특수문자 이스케이프/깨진 입력 · v6 마이그레이션 · 1회성 자동 OFF (19)
      ├─ AlarmPlanMathTest.kt          # v8: 평일 06:25 + 주말 08:25 선택 · 같은 시각 충돌(목록 순서) · 1회성 · 자정 넘김 · 금→토→일→월 · 알람별 창/민감도/스누즈/소리 · 밤새 연결 · afterMs 재예약 · upcoming (29)
      ├─ AlarmRingSessionTest.kt       # v8.1: 알람 울림 세션 키(중복 재생 방지) — 같은 알람=같은 세션 · 새 triggerAt/종류/알람 ID=새 세션 · 테스트 스누즈 재알람=새 세션 (7)
      ├─ AlarmOutputModeTest.kt        # v8.3: 출력 방식 — 기본 둘 다 · 저장값 없음/빈값/알 수 없음→둘 다 · 이름 왕복 · shouldPlaySound/shouldVibrate · 라벨(소리/진동/둘 다) · 상태 문구 · prefs 키 · 알람 울림 로그 줄 (11)
      ├─ AlarmPerAlarmOutputModeTest.kt # v8.4: 알람별 출력 방식 — 코덱 v2 왕복(모드별·null) · v1 12필드 호환(null→전역 폴백) · 빈/미지 값 null · v1+v2 혼합 디코딩 · parseOrNull · effectiveFor(명시 값 우선/이전 알람 전역 폴백/알람 없음 전역) · 마이그레이션·기본 알람 null · outputBadge · 스마트/백업/스누즈 알람별 해석(서로·전역과 무관) · 스누즈 같은 알람 방식 보존 · 삭제된 알람 ID→전역 · 테스트는 가장 가까운 활성 알람의 방식 · 로그 줄 라벨+출력 요약 (17)
      ├─ MovementActivityV82Test.kt    # v8.2: 회전은 |a| 로 안 보이고 3축 σ 로 잡힘 · 잡음은 바닥 아래(오작동 없음) · 센서 고정/정지/움직임 진단 줄 · 최대 축변화 · 기존 |a|-only 경로 호환 (8)
      ├─ HrMeasurePolicyTest.kt        # v8.2 → v8.5: 심박 35초·1회 정책 · 재시도 조건 · RealtimeFrameTrace 패킷 요약(0값·오류·0x1E/0x9E 회신·0xEE 웜업·0x6A·기타 원본 hex) (8)
      ├─ V85ProtocolFixesTest.kt       # v8.5: HrQueryPolicy(1.5초 뒤 첫 조회·1초 간격·값이 와도 필요 개수까지 계속) · AccelResponseTrace(원본 hex 2개·고유 수·다른 subtype·reset) · 실제 R10 RAW 캡처 패킷 디코딩(값 변화·σ) (8)
      ├─ V86RawStreamTest.kt           # v8.6: A1 04 04 / A1 02(참고) / 재부팅 08 01 패킷 · 기본값 · 모드/단계 순서(HR 먼저 → RAW → 스트림 · RAW 중 0x69 금지 · 폴백) · 10초 테스트 정책/요약 · RAW 캡처 24샘플 → 3축 σ → M·점수 → 지속 트리거 · 고정값은 M=0 · 0x16 파싱/쓰기 (18)
      ├─ V87MainTabTest.kt             # v8.7: 메인 2탭 정책(기본 알람 탭 · 위치↔탭 · 범위 밖→알람 · 저장 이름 복원/왕복 · showsDiagnostics · 상태 키) + RAW 스트림 기본 OFF · 기본 상태는 POLL_ONLY + 창 안 심박 2분 주기 · RAW 선택 시 HR_THEN_RAW/RAW_ONLY 보존 (8)
      ├─ V88PersistenceAndWindowTest.kt # v8.8: 실기 로그 재현(06:23:30 0.55 → 06:24:00 0.05 → 06:24:30 0.55 → 발동) · 고립된 1회는 발동 안 함 · 4구간 창 밖으로 밀려남 · 슬라이딩 창 초기화 · 기상 창 5~60분 옵션/보정/드롭다운 목록/코덱 호환/안내 문구 (11)
      └─ V89HrLogIntervalSelectorTest.kt # v8.9: 밤사이 0x16 심박 로그 간격 선택기 — 기본 5분·허용값 밖→5분 · 선택지/라벨/위치 왕복 · UI 안내 문구·하루 개수(288/144/48) · 쓰기 판정(꺼짐→쓰기 · 불일치→쓰기 · 일치→생략 · 링 값 유지+켜짐→생략 · 링 값 유지+꺼짐→켜기만) · read-modify-write 패킷(extra 4B echo·체크섬) · 반영 확인/불일치/실패 문구 · 실기 30분→5분 시나리오 (13)
```

### 단위 테스트가 검증하는 것 (v8.9: 총 367개)

- `A1 03 00…00 A4` 요청 패킷 16바이트·체크섬, 12비트 signed Y/Z/X 디코딩(`g = raw/512`, `g → m/s²`), 10초 구간 집계·배치, 기상 창 경계
- **v3/v4**: 배터리·심박·SpO2·걸음 패킷/파서, CRC-16/MODBUS(`0x4B37`)·재조립, 수면 0x27/체온 0x25/SpO2 0x2A/HRV 0x39/심박 0x15 파서, 값 필터·중앙값, 걸음 kcal 수정, 이력 plan(`clientRecordId`), 6종 Health Connect 레코드·요구 권한
- **v5/v5.1**: `AutoSyncPolicy` 경계(15분 · 5분 쿨다운 · 시계 역행), `NotificationStatus` 문구·중복 게시 억제
- **v6**: `SmartAlarmEngine` (기준선 p25 · 강한 교호작용 즉시 트리거 · 지속 트리거 · ΔHR<2bpm 교호작용 비활성 · 오래된 심박 무시 · 심박 기준선 이하 억제 · 창 끝 완화 · 민감도 프리셋 · 데이터 없음 시 초기화 · `EpochAccumulator`), `SmartAlarmScheduleMath` (요일 반복 · 자정 넘김 · 창 · 밤새 연결 시작 · 기상 완료 뒤 재예약), `SmartAlarmVerifier` (0x27 단계 경계 · 민감도 조언 · 요약 문구 · 인코딩 왕복)
- **v7**: `BridgeLog` 버퍼(300줄 제한 · `HH:mm:ss  ` 접두어 · `clear()` · `setStatus()`)
- **v8**: `AlarmItemTest` (요일 마스크 요약 · 카드 문구 `창 25분 · 보통 · 스누즈 5분` · `sanitized()` 범위 보정 · 코덱 왕복 — `|`/줄바꿈/`%` 이스케이프, 깨진 줄 무시 · v6/v7 반복 모드→요일 마스크 마이그레이션 · 기본 알람 `07:00 매일 OFF` · 1회성만 자동 OFF), `AlarmPlanMathTest` (평일 06:25 + 주말 08:25 조합의 토/일/월 전환 · 같은 시각 충돌 시 목록 순서 · 1회성 다음 날/자정 넘김 · 각 요일/자정 넘김 · 알람별 창·민감도·스누즈·소리 전달 · `onlyInWindow` 밤새 연결 8시간 전 · 기상 완료 뒤 `afterMs` 재예약 · `upcoming` 정렬)
- **v8.1**: `AlarmRingSessionTest` — 세션 키 `kind|triggerAtMs|alarmId` (같은 알람은 같은 키 = 소리 중복 시작 없음 · 새 triggerAt/종류/알람 ID = 새 세션 · null/빈 알람 ID 동일 · `AlarmRingRequest.sessionKey` 일치 · 테스트 스누즈 10초 재알람은 새 세션)
- **v8.2**: `MovementActivityV82Test` — 일정한 1g 로 천천히 회전하면 `|a|` 표준편차는 바닥(0.08) 아래로 M=0 이지만 3축 σ 는 M=1.0 기준(0.60)을 넘음 → 심박 상승(+8bpm)과 같은 구간에 첫 구간 트리거 · 센서 잡음(±1~2LSB)은 σ3축 0.037 < 바닥 0.08 이라 M=0(헤어트리거 없음) · 같은 원값 180번이면 고유 1개·범위 한 값·σ 0·축변화 0(진단 줄로 센서 고정 확인) · 잡음만 있으면 고유 4개·σ3축 0.037·최대 축변화 0.06 · 3축 최대 축변화 계산 · 빈 구간 진단 문구 · |a|-only 경로는 v8.1 과 동일. `HrMeasurePolicyTest` — 20초·2회·0.8초 상수, 재시도는 값 없음+남은 시도+연결 상태일 때만, `RealtimeFrameTrace` 가 0값/유효값/오류 코드/타입 불일치(기타)/0x1E 값0·값있음/0x6A 를 세고 `수신 패킷 없음`·hex 앞부분 10바이트를 요약
- **v8.3**: `AlarmOutputModeTest` — 기본값 = `SOUND_AND_VIBRATE`(둘 다) · 저장값이 없거나(null) 빈 값·알 수 없는 문자열이면 기본 `둘 다`(기존 설치 마이그레이션) · 세 모드 이름 저장 왕복 · `shouldPlaySound`/`shouldVibrate` 표(둘 다=TT, 소리만=TF, 진동만=FT) · 라벨 `소리`/`진동`/`둘 다` · 요약·상태 문구 · `alarm_output_mode` 키 고정 · 알람 울림 로그 줄(소리+진동 / 소리만 진동 없음 / 진동만 소리 없음·페이드인 없음)과 폴백 로그
- **v8.4**: `AlarmPerAlarmOutputModeTest` — `AlarmItemCodec` v2 가 알람별 `outputMode`(소리/진동/둘 다/null)를 그대로 왕복 · v8.3 이하의 v1 12필드 줄은 값 손실 없이 읽히고 `outputMode = null` · v2 의 빈 값·알 수 없는 이름은 null(→ 전역 폴백) · v1+v2 줄 혼합 디코딩 · `parseOrNull` 은 정확한 enum 이름만 · `AlarmOutputMode.effectiveFor(알람, 전역)` 은 알람별 명시 값을 전역보다 우선하고, 값 없는 이전 알람·알람 없음은 전역(없으면 `둘 다`)으로 폴백 · v6/v7 마이그레이션·기본 알람은 null → 전역을 따름 · `outputBadge`(`출력 소리`/`출력 진동`/`출력 둘 다`) · `AlarmRingingService.resolveAlarmFrom` 으로 스마트·백업·스누즈가 각 알람의 방식만 따르고(서로·전역 변경과 무관) **스누즈는 같은 alarmId 로 같은 알람의 방식을 보존** · 삭제된 알람 ID 는 null → 전역 폴백 · 테스트(`KIND_TEST`)는 가장 가까운 활성 알람의 방식을 미리보고 알람이 없으면 전역 폴백 · 로그 줄에 알람 라벨과 `출력 소리만/진동만/소리 + 진동`, 폴백 로그에 라벨 포함
- **v8.5**: `V85ProtocolFixesTest` + `HrMeasurePolicyTest`/`ColmiHealthProtocolTest` 갱신 — `parseRealtimeHr` 가 `0x1E` 와 **`0x9E`** 회신 모두에서 byte[1] BPM 을 읽고 **`0xEE`(웜업 중)는 238 bpm 이 아닌 0** 으로 처리 · `69 01 00`(QRing SDK) 시작 패킷 체크섬 `0x6A` · `HrQueryPolicy` 가 첫 조회 1.5초 뒤부터 1초마다, **값이 1개 들어와도 필요 개수(3)까지 계속 조회**하고 필요한 만큼 모으면 멈춤 · 스마트 심박 정책이 **35초 × 1회** 로 변경됨 · `RealtimeFrameTrace` 가 `0x9E` 회신을 `0x1E/0x9E` 로 세고 `값0`/`유효값`/`웜업` 을 구분하며 **회신 첫 hex 2개**와 **기타 패킷 원본 hex(최대 4개)** 를 요약 · `AccelResponseTrace` 가 첫 2개 `0xA1 0x03` 원본 hex·고유 축값 수(같은 패킷 반복=1)·다른 subtype(0x01/0x02/0x05, 첫 hex)·비-A1 무시·reset 을 처리 · **ha-colmi-ble 실제 R10 RAW 캡처 패킷 2개**가 기존 파서로 서로 다른 중력(~1g) 샘플로 풀리고 3축 σ·고유 2개로 잡힘
- **v8.6**: `V86RawStreamTest` (18개 추가 — 총 335개) — `A1 04 04` 시작 패킷 hex(`a1 04 04 … a9`)·`A1 02` 참고 상수(`… a3`)·재부팅 `08 01 … 09` · 기본값(RAW ON·심박 체크 ON)과 pref 키 · `modeFor`(HR_THEN_RAW / RAW_ONLY / POLL_ONLY · 창 전은 RAW 미사용) · `nextStep` 순서(**HR 먼저 → START_RAW → STREAM_RAW**, RAW 중에는 HR 단계로 돌아가지 않음 · RAW_ONLY 는 HR 단계 없음 · 폴백은 POLL) · RAW 중 `canStartHrSession=false` · `hrScheduledInWindow`(RAW OFF + 체크 ON일 때만) · 폴백/타임아웃 상수(6초 첫 샘플 · 30초 무음 · 800 ms settle · 30초 진단) · 10초 테스트 정책(10_000 ms)과 요약 줄 · **ha-colmi-ble 실제 R10 RAW 캡처 24샘플**(1 Hz)을 `EpochAccumulator`→`SmartAlarmEngine` 에 넣으면 σ3축 5.536·고유 22·M=1.0·score 0.40 이 되고 3구간 지속으로 **트리거** · 같은 패킷 30번(단발 폴링 고정값)은 σ 0·M 0·트리거 없음 · `0x16` 설정 파싱(켜짐 1/꺼짐 2·간격·extra 4B)·read-modify-write 쓰기 패킷(extra echo) · 보수적 간격 10분
- **v8.7**: `V87MainTabTest` (8개 추가 — 총 343개) — `MainTabPolicy`: 기본 탭 `알람`(position 0) · `진단 · 테스트`(position 1) · 탭 수 2 · `fromPosition`(−1/2/99 → 알람) · `stateName`/`fromStoredName` 왕복 · null/빈 값/대소문자 다름/알 수 없는 이름 → 알람 · `showsDiagnostics`(알람=false, 진단=true) · 저장 키 `main_selected_tab` · **RAW 스트림 기본 OFF**(`RawStreamPrefs().rawStreamEnabled=false`, `DEFAULT_RAW_STREAM_ENABLED=false`, `hrWithRaw=true`) · 기본 prefs 로 `modeFor(true)` = `POLL_ONLY` · `nextStep(POLL_ONLY, …)` = `POLL` · `hrScheduledInWindow(false, true)=true` · `canStartHrSession(false)=true` · RAW 를 직접 켰을 때(`HR_THEN_RAW` / `RAW_ONLY` / 창 전 `POLL_ONLY`)와 `canStartHrSession(rawActive=true)=false` 는 v8.6 그대로
- **v8.9**: `V89HrLogIntervalSelectorTest` (13개 추가 — 총 367개) — **기본값 5분**: `HrLogIntervalChoice.DEFAULT = FIVE`(5분) · `fromStoredName(null/빈 값/공백/SEVEN/five/`TEN `/KEEP_MINUTES)` 전부 → `FIVE`(5분) · 모든 선택지 이름 왕복 · `PREF_KEY = hr_log_interval_choice` · 선택지 순서 `FIVE·TEN·THIRTY·KEEP` · 라벨 `5분/10분/30분/링 값 유지` · `fromMinutes(5/10/30)` 만 매핑(15/0/null→null) · 드롭다운 위치 0~3 왕복·범위 밖→5분(기본이 0번 자리) · **UI 문구**: `SETTING_LABEL = 밤사이 심박 기록 간격 (0x16)` · `NOTE_TEXT = 기본 5분 · 5분 = 하루 288개 · 10분 = 144개 · 30분 = 48개 / 다음 링 연결·동기화 때 반영` · `dailySamples(5/10/30) = 288/144/48`(0·음수→0) · **쓰기 판정**: 꺼짐(간격 같음→`OFF_TO_ON`, 다름→`OFF_AND_INTERVAL`) 전부 쓰기·켜짐+불일치→`INTERVAL_CHANGE`(`30분 → 5분 쓰기`)·켜짐+일치→`ALREADY_MATCHES` 생략·`링 값 유지`+켜짐(간격 0/5/10/30/60/255)→`KEEP_ENABLED` 생략·`링 값 유지`+꺼짐→`KEEP_OFF_TO_ON`(간격 30 그대로 · 0/4→보수적 10 · 5→5) · **패킷**: `16 02 01 05 05 00 00 01 … 24`(5분) · `… 0a … 29`(10분) · `… 1e … 3d`(30분) 체크섬 통과 · extra 4B 그대로 echo · 파싱 왕복 · 원본 설정 불변 · **문구**: `0x16 심박 간격: 30분 → 5분 반영 확인` · `꺼짐·30분 → 켜짐·5분 반영 확인` · `꺼짐 → 켜짐 · 5분 반영 확인` · 불일치 `… 재조회 30분(켜짐) — 링이 반영하지 않았습니다` · 쓰기 실패·재조회 응답 없음·0x16 응답 없음·0x15 없음 상태 문구 · **실기 시나리오**: 2026-12-29 아침 상태(켜짐·30분·extra 05 00 00 01)에서 기본 5분 → 쓰기 패킷 `16 02 01 05 … 24` → 링 5분 보고 → `30분 → 5분 반영 확인` → 다음 동기화는 생략 → 10분으로 바꾸면 `5분 → 10분 쓰기`
- **v8.8**: `V88PersistenceAndWindowTest` (11개 추가 — 총 354개) — **실기 로그 재현**: 25분 창·목표 06:25 에서 `06:23:30`(σ3축 5.474 · ΔHR +2.0 → score 0.55 > 임계 0.4208) 은 `보류: 점수 초과·지속 부족 (최근 2분 1/2회)`, `06:24:00`(score 0.05, 연속 0·창에는 1회 남음), `06:24:30`(σ3축 0.661 · ΔHR +2.0 → score 0.55 > 0.4153) 에서 `최근 2분 2/2회 — 기상 발동` 으로 `PERSISTENCE` 트리거 · **고립된 1회는 발동 안 함**: 처음 초과 뒤 4구간 잠잠하면 창에서 밀려나고(`recentHits` 1→0), 다시 고립된 초과(1/2)도 보류, 바로 다음 구간 초과에서 창 [miss, miss, hit, hit]=2회로 발동 · `[hit, miss, miss, hit]` 도 2회로 발동 · `resetConsecutive()` 가 슬라이딩 창도 비움 · 창 밖(목표 시각 이후) 구간은 창을 비움 · **창 길이**: `WINDOW_OPTIONS` = 5·10·15·20·25·30·35·40·45·50·55·60분(기존 15/25/30/45 포함) · `sanitizeWindowMinutes` 5~60 유지·밖은 기본 25 · `windowChoicesFor(22)` 는 22 를 끼워 넣고 정렬·중복 없음 · 코덱이 12개 창 길이와 22를 모두 왕복, v8.7 의 v1/v2 줄(창 25/45/30) 그대로 읽고 범위 밖 99는 25로 정리 · `AlarmPlanMath.windowStartMs(target, 5/25/60)` 과 `plan().windowMinutes` · `windowNoteText` `창 25분 — 06:00~06:25 … 30초 평가 50구간` · 자정 넘김 `창 45분 — 23:35~00:20 … 90구간` · 범위 밖은 기본 문구

---

## 12. 동작 세부 (개발자용 메모)

- **R10 연결 특성 대응**: 연결 타임아웃 45초, 폴링 간격 120ms, 응답 타임아웃 1초, 연속 10회 무응답 → 재연결, 링크 드롭 → backoff 1.5초 ×1.7(최대 15초), 연결+알림 구독 성공 시 backoff 초기화. 종료 시 `disconnect()` + `close()`.
- **포그라운드 서비스**: `foregroundServiceType="connectedDevice"` + `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `ServiceCompat.startForeground`. 스마트 알람 감시 중 `PARTIAL_WAKE_LOCK`(최대 12시간), 기상 완료 동기화 중 별도 WakeLock(최대 10시간)은 `finally`에서 반드시 해제.
- **v7 서비스 모드**: `BridgeForegroundService`에는 **스마트 알람 감시(`ACTION_SMART_START`/`ACTION_SMART_STOP`)**, **기상 완료 동기화(`ACTION_ALARM_DISMISSED`)**, **알림 중지(`ACTION_STOP`)** 만 남았습니다. 500ms 루프에서 30초 구간 경계마다 `EpochAccumulator.takeEpoch` → `SmartAlarmEngine.evaluate` → `decision.reason` 로그, 트리거면 `prefs.savePendingTrigger` + **`AlarmRingingService.start(...)` (v8.1 — v8 까지는 `AlarmNotifier.show`)** → 서비스 정리. 창 전 구간은 10분에 한 줄만 로그해 밤새 로그가 창 기록을 밀어내지 않게 합니다. `ACTION_ALARM_DISMISSED` 는 `runAutoHistorySync()` 를 실행하고 `finally` 에서 `capturedSleepSessions`/HRV/체온 계획으로 `SmartAlarmVerifier.verify` 를 실행해 `BridgePrefs.saveVerification` · `BridgeLog.setLastVerification` 에 저장합니다. 감시 중 `ACTION_ALARM_DISMISSED` 가 오면 `smartKeepAliveNext` 로 스마트 루프 `finally` 의 정리(`stopForeground`/`stopSelf`)를 잠시 보류합니다.
- **v7 메인 화면 1줄 상태**: `BridgeLog.status` 는 `대기 중` / `스마트 알람 대기 중 · 05:55부터 연결 (목표 06:25)` / `스마트 알람 기준선 수집 중 · 목표 06:25` / `스마트 알람 감시 중 · 목표 06:25` / `기상 완료 — R10 이력 동기화 중…` 같은 짧은 요약만 담고, 자세한 실측값은 `BridgeLog.lines`(로그 화면)로 보냅니다.
- **Android 11+ 패키지 가시성**: 매니페스트 `<queries>`에는 `com.google.android.apps.healthdata`(Health Connect)만 남아 있습니다.
- **Gradle wrapper 없음**: 워크플로가 `gradle/actions/setup-gradle@v4`의 `gradle-version: '8.10.2'`로 Gradle을 설치해 `gradle test assembleDebug`를 실행합니다.
- **Health Connect 버전**: `androidx.health.connect:connect-client:1.1.0-beta01` (compileSdk 35 / AGP 8.7.3에서 빌드되는 마지막 릴리스).
- **v4 Big Data 채널**: `onServicesDiscovered` 에서 서비스 `6E40FFF0…`(UART) 옆에 `DE5BF728…` 도 찾아 write `DE5BF72A…` · notify `DE5BF729…` 를 저장. TX 알림 중 `0xBC` 로 시작하는 것도 big data 채널로 보냅니다. Big Data 구독이 실패해도 UART 연결은 정상(`hasBigData=false`).
- **v4 이력 명령은 버튼 실행 중에만**: 감시·폴링 테스트·헬스 읽기와 동시에 돌지 않도록 `historySyncJob` 검사로 막고, 조회는 하나씩 순서대로(각각 짧은 타임아웃, 사이 350ms) 보냅니다.
- **v4 HRV 상한**: Health Connect 의 `HeartRateVariabilityRmssdRecord` 생성자가 1.0–200.0 ms 만 허용하기 때문에 링의 1바이트 값 중 201–255 는 기록하지 않습니다.
- **v4 체온 타입**: `BodyTemperatureRecord`(measurementLocation=FINGER)로 °C 값을 그대로 기록합니다.
- **v6/v7 테스트 알람**: `AlarmScheduler.scheduleTestAlarm(context, delayMs)` 는 `REQ_TEST` + `ACTION_TEST_ALARM` 만 사용합니다. 테스트 화면의 스누즈는 `TEST_SNOOZE_MS(10_000)` 카운트다운(`lifecycleScope` 코루틴) 뒤 `AlarmRingingService.stop()` 으로 끄고, 카운트다운이 끝나면 `ensureRinging()`(`AlarmRingingService.start`, v8 까지는 `AlarmRinger.start()` 직접 호출)으로 다시 울립니다. KIND_TEST 분기는 실제 알람의 `AlarmScheduler.cancelBackup/scheduleSnooze/scheduleNext` 와 `BridgeForegroundService.dismissAlarmAndSync` 를 호출하지 않습니다(대신 `AlarmScheduler.cancelTest`).
- **v8.1 알람 상태 전환**: `AlarmReceiver`(goAsync) → `AlarmRingingService.start(context, AlarmRingRequest)` → `startForegroundService()` → `onStartCommand`: 같은 `sessionKey` 면 소리를 다시 시작하지 않고, 새 세션이면 `startForeground(ID 2001, 알림)` → WakeLock 획득 → `AlarmRinger.start(soundUri)` → (새 세션만) `startActivity(AlarmActivity)` 시도. `AlarmActivity.onCreate`/`onNewIntent` 는 같은 `AlarmRingRequest` 로 `AlarmRingingService.start()` 를 부를 뿐 자기 소리 장치를 갖지 않아 중복 재생이 없습니다. `AlarmActivity.onDestroy` 도 더 이상 서비스를 멈추지 않습니다(사용자가 기상 완료/스누즈를 누를 때까지 계속 울림). `기상 완료`/`스누즈`(슬라이드·버튼·알림 액션 공통)는 `AlarmActions` → `AlarmRingingService.stop(context)`(`stopService` + `AlarmNotifier.cancel` + 폴백 정리) → 각각의 예약·동기화 로직. 테스트 경로는 `stop()` 후 10초 카운트다운/`scheduleTestAlarm(10s)` 로만 재알람.
- **v7 로그 화면**: `LogActivity` 는 `BridgeLog.lines` (`StateFlow<List<String>>`, `MAX_LINES = 300`)를 `repeatOnLifecycle(STARTED)` 에서 수집합니다. `맨 아래` 판정은 `scrollY + height >= child.bottom - 8`.
- **v8 다중 알람 저장**: `BridgePrefs` 의 `smart_alarm_items_v8` 키에 `AlarmItemCodec` 문자열 한 덩어리로 보관합니다(한 줄에 알람 하나, `|` 구분, 문자열 안의 `%`·`|`·줄바꿈은 이스케이프). 이 키가 없을 때만 v6/v7 키(`smart_alarm_enabled`·`smart_alarm_hour` …)를 읽어 `AlarmMigration.fromLegacy` 로 1개 알람을 만들고, 그 키조차 없으면 기본 알람 1개(`07:00 매일`, OFF)를 저장합니다. 켜진 알람이 있는지는 `hasEnabledAlarm()` 으로 판단합니다(예전 전역 `스마트 알람 사용` 스위치는 없어지고 알람별 스위치가 그 역할을 합니다). `기상 창에서만 R10 연결`(`onlyInWindow`)은 전역 설정으로 그대로 모든 알람에 적용됩니다.
- **v8 예약 흐름**: `AlarmScheduler.scheduleNext(context, afterMs)` → `cancelScheduled` → `AlarmPlanMath.planNext(loadAlarms(), max(now, afterMs), onlyInWindow)` → 감시 시작(`ACTION_WAKE_WINDOW_START`/`ACTION_OVERNIGHT_START`)과 백업(`ACTION_BACKUP_ALARM`) 두 `setAlarmClock` 예약에 `EXTRA_ALARM_ID` 를 실습니다. 스누즈(`ACTION_SNOOZE_ALARM`)도 같은 ID 를 유지합니다. `AlarmReceiver` 는 감시 시작 시 그 알람이 켜져 있는지 다시 확인하고(꺼졌으면 다음 알람 재예약), 백업·스누즈는 `AlarmNotifier.show(..., alarmId)` → `AlarmActivity.createIntent(..., alarmId)` 로 넘깁니다. `BridgeForegroundService.startSmartAlarmSession` 은 `prefs.findAlarm(alarmId)` 로 그 알람의 `windowMinutes`·`sensitivity` 를 쓰고, `AlarmActivity` 는 그 알람의 `snoozeMinutes`·`soundUri/Title`·`label` 을 씁니다.
- **v8 슬라이드 (`SlideToDismissView`)**: 순수 `View` 한 파일. `onMeasure` 높이 기본 76dp, `onDraw` 에서 둥근 트랙(캔버스 둥근 사각형) · 진행 채움 · 테두리 · 진행도 `(1 - 1.25p)` 로 페이드되는 `밀어서 기상 완료 >>>` 문구 · 원형 핸들(`→`, 완료 시 `✓`)을 그립니다. `ACTION_DOWN` 에서 `downThumbX` 를 잡고 `ACTION_MOVE` 로 `progress = (thumbX - leftCenter) / maxTravel`, 80%(= `THRESHOLD`)를 넘을 때 `performHapticFeedback(LONG_PRESS)`. `ACTION_UP` 에서 `progress ≥ 0.8` 이면 `DecelerateInterpolator` 120ms 로 끝까지 채우고 `Vibrator` 70ms + `onDismissed()` 호출, 아니면 `OvershootInterpolator(1.3)` 280ms 로 0 으로 복귀. 접근성: `contentDescription`·`className=Button`·`ACTION_CLICK` 을 받으면 즉시 완료. 완료 전에는 중복 호출을 무시합니다.
- **v8 알람 편집 다이얼로그 (`dialog_alarm_edit.xml`)**: 시각(TimePickerDialog) · 라벨 · 프리셋(매일/평일/주말/1회성 → 7개 요일 체크박스) · 창(5~60분 5분 간격 `Spinner` — v8.8부터, 그 전엔 15/25/30/45 라디오) · 민감도 · 스누즈(5/10) · 소리(`applyDraftSound` 로 초안 갱신). 편집 중 시스템 음원 선택 화면을 다녀와도 초안(`alarmDraft`)이 유지되어 같은 다이얼로그에 돌아옵니다. 저장 시 `upsertAlarm` → `scheduleNext` → 카드/상태 갱신, 삭제 시 확인 후 `deleteAlarm` → `scheduleNext`.
- **v8.2 가속도 활동도·진단**: `BridgeForegroundService.startSmartPoller` 의 `onSample` 이 `AccelSample`(xG·yG·zG)을 그대로 `EpochAccumulator.addSample(sample, atMs)` 에 넣습니다. `takeEpoch` 는 축별 Welford 분산으로 σ3축 `sqrt(σx²+σy²+σz²)` 를 `activityStdMs2`(움직임 활동도)로, `|a|` 표준편차·평균·최소·최대·고유 12비트 원값 조합 수(`uniqueSampleCount`, 1이면 센서 고정)·연속 샘플 최대 단일 축 변화(`maxAxisDeltaMs2`)를 진단 필드로 계산합니다. `SmartAlarmEngine.evaluate` 는 M 정규화에 `activityStdMs2` 를 쓰고(기본값 = `magnitudeStdMs2` 라 `|a|`-only 경로·기존 테스트는 그대로), 서비스는 창 안 1분(`ACCEL_DIAG_INTERVAL_MS = 60_000`) · 창 전 10분마다 `features.accelDiagnosticLine()` 을 로그로 남깁니다. **심박**: `HrMeasurePolicy.SMART_MAX_DURATION_MS = 20_000` · `SMART_MAX_ATTEMPTS = 2` · `RETRY_GAP_MS = 800`; `HealthPipeline.measureHeartRate(maxAttempts, retryGapMs)` 가 빈 값이면(measureRealTime 이 항상 `0x6A` 정지) `delay(retryGapMs)` 뒤 한 번 더 시도하고, `ColmiBleClient.measureRealTime` 은 받은 패킷을 `RealtimeFrameTrace`(0x69 값0/유효값/오류 코드 · 0x1E · 0x6A · 첫 2패킷 hex 10바이트)로 기록해 결과에 돌려줘 실패 로그에 붙입니다. 수동 `지금 읽기` 는 예전처럼 35초 1회 시도 그대로입니다.
- **v8.3 알람 출력 방식**: `AlarmOutputMode`(순수 Kotlin enum — `SOUND_ONLY`·`VIBRATE_ONLY`·`SOUND_AND_VIBRATE`, 기본 `SOUND_AND_VIBRATE`). `BridgePrefs.alarmOutputMode` 가 SharedPreferences 키 `alarm_output_mode` 에 `name` 문자열로 저장하고, `AlarmOutputMode.fromStoredName()` 이 null·빈 값·알 수 없는 값을 기본값으로 되돌립니다. `MainActivity` 의 `rgAlarmOutputMode`(`rbAlarmModeSound`·`rbAlarmModeVibrate`·`rbAlarmModeBoth`)는 바뀔 때만 `prefs.alarmOutputMode` 에 저장하고 선택 안내(`tvAlarmOutputModeNote`)·테스트 소리 줄·열린 편집 다이얼로그를 갱신합니다. 알람이 울릴 때는 `AlarmRingingService.onStartCommand`(및 `fallbackStart`)가 `AlarmRinger.start(item?.soundUri, mode)` 를 호출합니다 — `shouldPlaySound` 가 false 면 MediaPlayer/Ringtone 생성·45초 페이드인·`fadeRunnable` 을 시작하지 않고, `shouldVibrate` 가 false 면 `startVibration()` 을 부르지 않으며 `stop()` 이 항상 `vibrator.cancel()` 을 합니다. 진동은 `VibrationEffect.createWaveform(timings, amplitudes, 0)` 반복 패턴 그대로에 API 33+ `VibrationAttributes.USAGE_ALARM`, API 28~32 `AudioAttributes.USAGE_ALARM` 을 붙입니다. 알림(`AlarmNotifier`, 채널 `smart_alarm_fullscreen_v2` — 소리·진동 없음)과 `fullScreenIntent`·WakeLock·포그라운드 서비스는 모드와 무관하게 그대로 유지됩니다.
- **v8.4 알람별 출력 방식**: `AlarmItem` 에 `outputMode: AlarmOutputMode? = null` 을 추가합니다(null = v8.3 이하에서 올라온 자기 출력 방식 없는 알람 → 전역 폴백). `AlarmItemCodec` 은 **v2 13필드**(마지막에 `outputMode?.name ?: ""`)로 저장하고, 디코더는 **v1(12필드)** 도 그대로 받아 `outputMode = null` 로 읽습니다(v1/v2 줄 혼용 가능). 알 수 없는 이름·빈 값은 `AlarmOutputMode.parseOrNull()` 이 null 로 만듭니다. 적용 규칙은 한 곳 `AlarmOutputMode.effectiveFor(item, globalDefault) = item?.outputMode ?: globalDefault` 이고, `AlarmItem.effectiveOutputMode()`·`BridgePrefs.resolveAlarmOutputMode()` 가 이를 위임합니다. `AlarmRingingService.resolveAlarmFrom(items, request, nowMs)`(순수 Kotlin)이 스마트·백업·스누즈는 `items.firstOrNull { it.id == request.alarmId }`, 테스트는 `AlarmPlanMath.upcoming(...).firstOrNull()?.first ?: items.firstOrNull()` 을 고르고, 서비스·폴백은 `AlarmOutputMode.effectiveFor(item, prefs.alarmOutputMode)` 를 `AlarmRinger.start(item?.soundUri, mode)` 에 넘깁니다. 스누즈 예약은 같은 `alarmId` 를 유지하므로 같은 알람의 방식을 보존합니다. `AlarmActivity.outputModeForDisplay()` 와 `AlarmNotifier.notificationText()` 도 같은 규칙으로 울리는 알람의 실제 출력 방식을 보여 줍니다(알림 문구 끝에 `· 출력 …`). 로그는 `ringStartLogLine` 이 `알람 <라벨> · 출력 소리만/진동만/소리 + 진동 …`, `ringFallbackLogLine` 이 `알람 <라벨> · 출력 …` 을 남깁니다. UI: 메인 화면 전역 라디오는 **새 알람 기본값**으로 라벨·안내가 바뀌고(`새 알람 기본값: <모드> · …`), 카드마다 `tvAlarmCardMode` 배지(`item.outputBadge(prefs.alarmOutputMode)` = `출력 소리/진동/둘 다`), 편집 다이얼로그에는 `rgEditOutputMode`(`rbEditModeSound`/`rbEditModeVibrate`/`rbEditModeBoth`) + `tvAlarmEditOutputNote` 가 생겼습니다. 새 알람은 `prefs.alarmOutputMode` 로 시작하고, 저장 시 선택한 모드를 `saved.outputMode` 로 확정합니다(`sanitized()` 는 outputMode 를 유지). 미리보기·10초 테스트는 `BridgePrefs.previewAlarm()` 의 소리와 그 알람의 `effectiveOutputMode` 를 사용하고(알람 없으면 전역 기본값) 상태 줄·결과 문구·토스트도 그 모드에 맞춥니다.
- **v8.5 프로토콜 수정 (실기 로그 2026-12-28 06:07~06:22)**: ① **심박** — `ColmiHealth.parseRealtimeHr` 가 `0x1E` 와 `CMD_REALTIME_HR_REPLY = 0x9E`(=`0x1E|0x80`, lukr-99 ring-set `CMD_HR_POLL_RSP`) 모든 회신의 byte[1] 을 BPM 으로 읽고, `RT_HR_WARMING = 0xEE`(웜업 중)는 0 으로 돌려 238 bpm 오인을 막습니다. `ColmiBleClient.measureRealTime` 의 `collectFrame` 도 `0x9E` 를 HR 조회 회신으로 받아 `values` 에 넣습니다. 조회 조건은 `HrQueryPolicy`(첫 조회 1.5초, 간격 1초, `values.size < neededSamples` 동안 계속 — v8.4 의 `values.isEmpty()` 때문에 값 1개에서 멈추던 버그 수정). `HrMeasurePolicy.SMART_MAX_DURATION_MS = 35_000` · `SMART_MAX_ATTEMPTS = 1`(20초×2회는 재시도 때 웜업이 리셋되어 ~25초 웜업을 못 넘김), `HealthPipeline.measureHeartRate` 는 시작 subtype `[0x01, 0x00]` + `HR_SILENCE_RETRY_MS = 6_000`(0x69 프레임이 6초 없으면 QRing/Oudmon SDK의 `69 01 00` 재시도). `RealtimeFrameTrace` 가 `0x1E/0x9E N(값0·유효값·웜업 · 회신 첫 hex 2개)` + `기타 N [원본 hex 4개]` 를 요약합니다. ② **가속도** — `AccelResponseTrace` 가 `handleNotification` 의 모든 `0xA1` 패킷을 기록(첫 2개 `A1 0x03` 원본 hex·고유 축값 수·다른 subtype 첫 hex). `RingPoller` 는 연결마다 첫 2개 샘플에서 `0xA1 0x03 원본 응답: …`, 30개 이상 고유 1개면 `0xA1 0x03 응답이 고정값 — …`, 30초 폴링 줄에 `A1 0x03 고유 N개`. `EpochFeatures.accelDiagnosticLine()` 은 고유 1개일 때 `· 센서 고정(0xA1 0x03 캐시값)` 을 덧붙입니다. ③ `MainActivity` 에 `btnQuickSensorDiag` / `tvQuickDiagResult` — 한 번 연결해 8초 `0xA1 0x03` 폴링(원본 hex·σ3축·고유 수) → 35초 `HealthPipeline.measureHeartRate`(0x69 + 0x9E) 결과를 화면과 로그(`[빠른 진단] …`)에 남깁니다. `0x69` 세션 중 `0xA1` 폴링은 기존처럼 멈춰 있습니다(같은 pollSession 루프에서 순차 실행).

- **v8.6 RAW 스트림 · 순서 · 0x16 심박 로그 설정**:
  - **프로토콜(근거)**: ① 시작 `A1 04 04` = `a1 04 04 00*12 a9` — ha-colmi-ble `colmi_codec/motion.py` `get_raw_start_packet()`, 같은 저장소 `testdata/r10-variant-orviwan.jsonl` (`# variant: orviwan A1 04 04 push mode`, `# start_frame: a10404…a9`; 1 Hz로 `A1 01/02/03/05` 푸시), orviwan `docs/guides/raw_accelerometer_and_gestures.md` (`RAW_ON_PACKET = bytes([0xA1, 0x04, 0x04, 0…, 0xA9])`). ② 정지 `A1 02` = `a1 02 00*13 a3` — R02/R06/R07 에서만 benign(ha-colmi-ble `get_raw_stop_packet`); **R10/R11/R12 는 `A1 02`·`69 06 04` 정지에 링이 웨지(LED 고정 · 충전까지 BLE 불통)** — ha-colmi-ble `const.py` `needs_reboot_on_motion_stop()` (“Field data (2026-12-13) confirms … stopping it bricks the ring”), v0.7.2 릴리스 노트. 그래서 상수만 남기고 **전송하지 않는다**. ③ 정지 대신 **재부팅 `08 01`** = `08 01 00*12 09` — ha-colmi-ble `colmi_codec/reboot.py` `REBOOT_PACKET`, `api.py` `_confirm_motion_stopped` 의 R10/R11/R12 경로(“skip the stop frames entirely and reboot immediately to reset the ring's state machine”). `ColmiBleClient.stopRawStreamBestEffort(settleMs=500, timeoutMs=2000)` 이 연결이 살아 있으면 보내고 로그 `RAW 스트림 정지(재부팅 08 01) 전송 완료` / 실패 시 `RAW 스트림 정지 전송 실패 — 링이 충전 전까지 BLE 불통일 수 있음`.
  - **정책 (`RawStreamPolicy`, 순수 Kotlin)**: `modeFor(inWindow, rawEnabled, hrWithRaw)` → `HR_THEN_RAW`(둘 다 ON) · `RAW_ONLY`(심박 체크 OFF) · `POLL_ONLY`(RAW OFF 또는 창 전). `nextStep(mode, rawActive, hrDone, fallback)` → `MEASURE_HR_THEN_RAW` → `START_RAW` → `STREAM_RAW`; rawActive 면 언제나 `STREAM_RAW`(HR 단계로 되돌아가지 않음) · fallback 이면 무조건 `POLL`. `canStartHrSession(rawActive) = !rawActive`. `hrScheduledInWindow(rawEnabled, hrWithRaw) = !rawEnabled && hrWithRaw`. 시간 상수: `RAW_TEST_DURATION_MS = 10_000`, `HR_STOP_SETTLE_MS = 800`, `RAW_START_CONFIRM_MS = 6_000`, `RAW_SILENCE_FALLBACK_MS = 30_000`, `RAW_DIAG_INTERVAL_MS = 30_000`, `RAW_STOP_SETTLE_MS = 500`, `RAW_STOP_TIMEOUT_MS = 2_000`. 기본값: `rawStreamEnabled = true`, `hrWithRaw = true` (사용자 결정: 낮은 확률로 실패해도 심박이 도움이 되도록 체크 ON — 라벨에 `창 시작에 1회 측정` 명시). 키: `raw_stream_enabled`, `hr_with_raw`, `raw_stream_may_be_running`, `raw_wedge_notice`.
  - **RingPoller `pollSession` 루프**: 매 반복 `inWindowProvider()`(서비스: `now >= smartWindowStartMs`) → 모드·단계 계산. `MEASURE_HR_THEN_RAW`: RAW 전 1회 배터리 `0x03` → `HealthPipeline.measureHeartRate(maxDuration 35초, 1회)` (`0x6A` 정지 포함) → `hrMeasuredForWindow = true` → `delay(800ms)` → 다음 반복에서 `START_RAW`. `START_RAW`: `client.startRawStream()`(채널 비우기 · `accelTrace.reset()` · `A1 04 04` · `rawStreamActive=true` · `onRawStreamState(true)` → prefs.rawStreamMayBeRunning=true). `STREAM_RAW`: `awaitAccelSample(1000ms)` 로 1 Hz 샘플을 받아 `onSample`(서비스의 `EpochAccumulator` → 3축 σ `M`) 에 넣고, `rawDiagAcc` 로 30초마다 `RAW 스트림: 샘플 N개 · σ3축 … · 고유 … · 평균 … m/s² · 누적 N개` 로그. 샘플을 `samples++`·`effectiveHz()` 통계에도 넣어 1분 텔레메트리에 반영. 스트림 중에는 `pollOnce`·배터리·걸음·심박·SpO2 를 일절 보내지 않는다. 폴백: 시작 쓰기 실패 · 6초 첫 샘플 없음 · 30초 무음 · 연결 끊김 → `rawFallbackForWindow = true` (이 RingPoller=이 창 동안 유지, 재연결해도 `POLL_ONLY`). `POLL` 분기에서는 창 안 HR 스케줄을 `hrScheduledInWindow && !rawFallbackForWindow && canStartHrSession` 로 제한(RAW OFF + 체크 ON일 때만 기존 2분 주기).
  - **가드**: `ColmiBleClient.rawStreamActive` 가 true 면 `measureRealTime` 이 즉시 errorCode `RT_BLOCKED_BY_RAW_STREAM = -1` 로 거절(`onLog("RAW 스트림이 실행 중이라 0x69 실시간 측정을 시작하지 않습니다 …")`), `HealthPipeline.measureHeartRate`/`measureSpo2` 도 건너뜁니다. `close()`/`connect()` 에서 `rawStreamActive=false`.
  - **종료 · 자동 동기화 순서**: 스마트 루프가 알람 발동·목표 도달로 끝나면 `stopSmartPoller(stopRawOnExit=false)` → 연결만 닫고 RAW 스트림은 남긴다(prefs.rawStreamMayBeRunning=true 유지). 기상 완료 `ACTION_ALARM_DISMISSED` → `runAutoHistorySync` 가 **먼저** 연결·이력 동기화(`0x27`→`0x25`→`0x2A`→`0x39`→`0x15`→걸음) → 그 뒤에 `prefs.rawStreamMayBeRunning` 이면 `stopRawStreamBestEffort()` 로 재부팅 `08 01` → 플래그 해제. 자동 동기화 연결 실패 시에는 `rawWedgeNotice=true` + 로그(충전기에 잠깐 올렸다 떼고 `링 이력 동기화`), 메인 화면 빨간 경고(`tvRawWedgeNotice`)·알람 화면 문구(`rawStreamHint()`). 버그 방지용으로 알림 `중지`(ACTION_STOP)·`onDestroy`·`autoHistorySync OFF` 일 때만 스마트 루프 종료 시 바로 best-effort 정지(`stopRawOnExit=true` → poller finally 의 `NonCancellable` 에서 재부팅). 수동 `링 이력 동기화` 도 성공 뒤 같은 정지를 수행하고 `rawWedgeNotice` 를 지운다.
  - **10초 테스트**: `MainActivity.toggleRawStreamTest` — 연결 → `startRawStream()` → 10초동안 `awaitAccelSample` → `EpochAccumulator.takeEpoch` → `RawStreamPolicy.rawTestSummaryLines()` (`RAW 스트림: 샘플 24개 · σ3축 5.536 · 고유 22개 · 평균 … m/s²`, `A1 0x03 첫 hex: …`, `A1 패킷: A1 0x03 24개(고유 22개) · 기타 subtype 3 [0x01 … | 0x02 … | 0x05 …]`, 모두 같은 값이면 경고) → `finally` 에서 재부팅 정지 + 경고. 버튼 `btnRawStreamTest` · 결과 `tvRawStreamTestResult`.
  - **UI**: `activity_main.xml` 섹션 4에 `switchRawStream`(`실험적: RAW 스트림 (실시간 움직임) 사용`, v8.6 기본 ON → **v8.7 진단·테스트 탭으로 이동 · 기본 OFF**) · 경고 줄 · `cbHrWithRaw`(`심박수도 같이 보기 (창 시작에 1회 측정)`, 기본 ON → v8.7 `심박수도 같이 보기 (기본 ON)`) · 동적 안내 `tvRawStreamNote`; 섹션 6에 `btnRawStreamTest`/`tvRawStreamTestResult`; 섹션 7 에 `tvRawWedgeNotice`.
  - **심박 이력 0x15 0xFF 조사(수동 vs 자동)**: 수동 `지금 R10에서 배터리 · 헬스 읽기 (1회)` 는 배터리→걸음→**실시간 `0x69` 심박(35초)**→SpO2 이고 이력 동기화가 아니다. 이력 동기화는 수동(`toggleHistorySync`)과 자동(`autoHistorySyncSteps`) 모두 **같은 `HistorySync.run` · 같은 `HistoryToggles.from(prefs)` · 같은 순서**를 쓴다. `0x15` 는 12-25 14:36 (스마트 알람이 생기기 전), 12-27 10:11, 12-28 06:22 모두 `15 ff`(빈 응답)였고 그때마다 QRing 수면 화면 심박도 `--회/분` 이었다 — 즉 **밤중 `0x69` 세션이 지운 게 아니다**. ha-colmi-ble `switch.py` `ColmiRingHrMonitoringSwitch`: 링의 `0x16` `켜짐` 바이트가 꺼짐이면 “기록을 하지 않고 매 일일 심박 로그 조회에 no data 를 답한다”(샘플링 간격과 무관). 그래서 `HistorySync.syncHeartRateHistory` 의 `NoData` 에서 `diagnoseHrLogSettings()` — `16 01` 조회 → `16 01 <켜짐1/꺼짐2> <간격> <extra>` 로그 → 꺼짐이면 읽은 extra 4B 를 echo 하는 `16 02 01 <간격> <extra>` 로 켜기(read-modify-write, 간격이 5~255 밖이면 10분) → 350ms 뒤 재조회로 확인. 응답이 없으면 `0x16 응답 없음` 로그만 남기고 계속(기존과 동일). `0x15` 가 데이터를 주거나 `0x16` 이 켜짐이면 그대로 진행. 로그 예: `심박 로그 설정(0x16): 기록 꺼짐 · 간격 0분 — 링이 주기 심박을 저장하지 않아 0x15가 항상 0xFF가 됩니다. 기록 켜기 시도(간격 10분)` → `기록 켜짐 확인 · 간격 10분 — 오늘 밤부터 링이 심박을 저장하고 내일 동기화부터 0x15에 값이 들어옵니다 (지난 밤은 소급 저장 안 됨)`.
- **v8.7 메인 2탭 · RAW 스트림 기본 OFF**:
  - **탭 UI (`activity_main.xml` · `MainActivity`)**: 루트를 `LinearLayout(rootMain)` — 제목 · `TabLayout(tabLayoutMain)` (`TabItem` 2개: `알람`, `진단 · 테스트`, `tabMode=fixed` · `tabGravity=fill` · indicator/selected 색은 테마 `colorPrimary`) · `ScrollView(rootScroll)` 순서로 두고, 스크롤 안에 두 컨테이너 `containerAlarmTab`(기본 표시) · `containerDiagnosticsTab`(`visibility=gone`)을 둠. `MainActivity.setupMainTabs(savedTabName)` 이 `addOnTabSelectedListener` 를 붙이고 `selectMainTab` → `applyMainTab(tab, scrollToTop)` 이 **두 컨테이너의 visibility 만 바꿈** — Activity 재생성·프래그먼트 교체 없이 `pollTestJob`/`quickDiagJob`/`rawTestJob`/`healthReadJob`/`historySyncJob` 코루틴과 각 결과 TextView·입력값이 그대로 유지됨. 탭 재탭 시에만 스크롤 맨 위로. 화면 회전·프로세스 복원은 `onSaveInstanceState` → `STATE_KEY_SELECTED_TAB = "main_selected_tab"` 에 `currentTab.name` 저장, `onCreate` 에서 `MainTabPolicy.fromStoredName` 으로 복원(모르는 값이면 `알람`). `MainTab`/`MainTabPolicy` 는 순수 Kotlin(`MainTab.kt`).
  - **탭 분배**: `알람`(홈, 기본) = 요약 문구 · `1. 권한 · 배터리` · `2. 콜미 R10 연결` · `3. 배터리 · 헬스 데이터` + Health Connect + 링 저장 이력 동기화 + 자동 동기화 · `4. 스마트 알람`(기본 출력 방식 라디오·다음 알람·`+ 알람 추가`·알람 카드 목록·`정확한 알람 · 전체 화면 권한 확인`·전체 화면 알림 경고/허용·`기상 창에서만 R10 연결`·`심박수도 같이 보기`) · `현재 상태`(`tvStatus` + `tvRawWedgeNotice`). `진단 · 테스트` = 탭 안내 문구 · `5. 알람 화면 · 소리 테스트` · `6. 진단`(60초 폴링·빠른 원시 진단·RAW 스트림 10초 테스트) · `7. 실험적 기능 — RAW 스트림`(토글 + GATT 147 경고 + `tvRawStreamStateNote` 동적 상태) · 최근 기상 검증 · `로그 보기`. 기존 뷰 ID 전부 그대로.
  - **RAW 스트림 기본 OFF**: `RawStreamPolicy.DEFAULT_RAW_STREAM_ENABLED = false` · `BridgePrefs.rawStreamEnabled` 키(`raw_stream_enabled`)와 저장값은 그대로라 마이그레이션 없음 — 저장값이 없을 때만 `false`, v8.6 에서 사용자가 직접 끈 OFF·직접 켜 둔 ON 모두 그대로 유지. `hrWithRaw` 기본 ON 유지. `MainActivity.updateRawStreamNote()` 가 `알람` 탭의 `tvRawStreamNote`(심박 체크박스 안내)와 `진단 · 테스트` 탭의 `tvRawStreamStateNote`(RAW 토글 현재 상태)를 함께 갱신. `switchRawStream` 문구는 `실험적: RAW 스트림 (실시간 움직임) 사용` 그대로, 경고 배너를 GATT 147 확인 내용으로 교체; 체크박스 문구는 `심박수도 같이 보기 (기본 ON)`. `RingPoller`/`Stopping` 로그·주석의 `기본 ON` 표현도 v8.7 기본 OFF로 정리(동작 코드 변경 없음).
- **v8.8 슬라이딩 창 지속 판정 · 기상 창 길이 5~60분**:
  - **슬라이딩 창 (`SmartAlarmEngine`)**: `PERSISTENCE_WINDOW_EPOCHS = 4`(30초 × 4 = 약 2분). 엔진에 `elevatedHistory: ArrayDeque<Boolean>` 를 두고 **창 안 유효 구간이 평가될 때마다** 초과 여부를 `recordElevation(elevated)` 로 넣는다(4개를 넘으면 가장 오래된 것 제거). `evaluate` 는 `recentHits = elevatedHistory.count { it }` · `recentEvaluations = elevatedHistory.size` 를 계산하고, 지속 트리거를 `elevated && recentHits >= required && (!lowHrSuppressed || m >= SUPPRESSED_MIN_M)` 로 판정한다(예전 `consecutiveElevated >= required` 대체). `required` 는 그대로 `persistenceWithHr`(2) / `persistenceWithoutHr`(3) / `SUPPRESSED_PERSISTENCE`(4) / 민감도 프리셋. `consecutiveElevated`(연속 카운트)는 진단용으로 남아 있고, `EpochDecision` 에 `recentHits` · `recentEvaluations` 필드가 추가됐다. 데이터 없는 구간(샘플 < 10)은 `recordElevation(false)` 로 "초과 아님"을 기록하고, 창 시작 전·창 밖 구간은 `elevatedHistory.clear()`, `resetConsecutive()`(장시간 멈춤 재정렬)은 연속 카운트와 창을 함께 비운다. 로그: `보류: 점수 초과·지속 부족 (최근 2분 1/2회) · score=…` / `보류: 움직임만↑ 심박 변화 없음 (최근 2분 1/2회) · …` / `보류: 움직임만↑ 심박 기준 이하 (ΔHR=… · 억제 최근 2분 4/4회, M=…) · …` / `score=… → 기상 트리거 (최근 2분 2/2회 — 기상 발동)` / `→ 기상 트리거 (강한 움직임 최근 2분 4/4회 · 심박 기준 이하)`. (N = 최근 4구간 창 안 초과 횟수, M = 필요한 횟수 — 예전 `(1/2)` 의 분모 의미 그대로.)
  - **기상 창 길이 (`AlarmItem` · `AlarmItemCodec` · `dialog_alarm_edit.xml` · `MainActivity`)**: `WINDOW_MIN_MINUTES = 5` · `WINDOW_MAX_MINUTES = 60` · `WINDOW_OPTIONS = (5..60 step 5).toList()`(12개, v8.7 의 15/25/30/45 포함). `sanitized()` 의 `windowMinutes` 는 `sanitizeWindowMinutes()` 로 5~60 범위면 그대로, 밖(99·4·0 등)이면 기본 25. **저장 형식·키는 그대로**(`AlarmItemCodec` v2 13필드 · v1 12필드)라 마이그레이션 없음 — v8.7 이하 저장값(15/25/30/45)은 그대로 유효. `windowChoicesFor(current)` 는 기본 목록에 현재 값이 없으면(예 22분) 끼워 넣어 정렬해 드롭다운에서 선택 상태를 보존한다. 다이얼로그의 옛 `rgEditWindow`/`rbEditWindow15·25·30·45` 라디오 4개를 `Spinner(spEditWindow)` + 안내 줄(`tvAlarmEditWindowNote`)로 교체 — `ArrayAdapter` 라벨 `${it}분`, 선택 변경 시 `alarmDraft = copy(windowMinutes=chosen)` → `refreshAlarmDraftUi()`, 저장 시 `windowOptions[spWindow.selectedItemPosition]`. 안내 문구는 `AlarmItem.windowNoteText(hour, minute, windowMinutes)`(순수 Kotlin, 단위 테스트): `창 25분 — 06:00~06:25 사이에 깊지 않은 잠이 보이면 먼저 깨웁니다 · 30초 평가 50구간`(자정 넘김은 `23:35~00:20`).
  - **v8.7 유지 확인**: 2탭(`알람` / `진단 · 테스트`) · RAW 스트림 기본 OFF(`DEFAULT_RAW_STREAM_ENABLED = false`) · `0x9E` 심박 회신 · `0x16` 심박 로그 설정 · 알람별 `outputMode` — 이번 버전에서 손대지 않았다.
- **v8.9 밤사이 0x16 심박 기록 간격 선택기 (`HrLogIntervalPolicy` · `HistorySync.applyHrLogInterval` · `MainActivity`)**:
  - **순수 정책 (`HrLogIntervalPolicy.kt`)**: `HrLogIntervalChoice` enum(`FIVE` 5분 · `TEN` 10분 · `THIRTY` 30분 · `KEEP` 링 값 유지, `minutes: Int?`, `DEFAULT = FIVE`) — `PREF_KEY = "hr_log_interval_choice"`, `OPTIONS`/`FIXED_OPTIONS`/`labels()`, `fromStoredName()`(null·빈 값·허용값 밖 → 기본 5분), `fromMinutes()`, `indexOf()`/`choiceAt()`. `HrLogIntervalPolicy.plan(current, choice)` → `HrLogIntervalAction.Skip(reason, message)` 또는 `Write(targetIntervalMinutes, reason, message)` — `REASON_*` 6종(`KEEP_ENABLED` · `KEEP_OFF_TO_ON` · `ALREADY_MATCHES` · `OFF_TO_ON` · `OFF_AND_INTERVAL` · `INTERVAL_CHANGE`). 문구는 `appliedMessage(before, after)`(`0x16 심박 간격: 30분 → 5분 반영 확인` · 꺼짐→켜짐 두 형태) · `mismatchMessage` · `writeFailedMessage` · `confirmUnavailableMessage` · `responseMissingMessage` · `statusAfterNoData`. `SETTING_LABEL` · `NOTE_TEXT`(기본 5분 기준) · `APPLIED_LATER_TEXT` · `dailySamples(분)`(1440 ÷ 분).
  - **저장 (`BridgePrefs.hrLogIntervalChoice`)**: SharedPreferences 키 `hr_log_interval_choice` 에 `name` 문자열 — 키가 없는 v8.8 이하 설치와 허용값 밖 값은 모두 `FIVE`(5분)으로 읽힌다(마이그레이션 없음).
  - **동기화 적용 (`HistorySync`)**: `run()` 이 `prefs.hrLogIntervalChoice` 를 `syncHeartRateHistory(...)` 에 넘기고, `0x15` 요청 **전에** `applyHrLogInterval(client, choice, log)` — `심박 로그 설정(0x16) 확인: 16 01 …` → `readHrLogSettings()`(응답 없으면 `HrLogIntervalPolicy.responseMissingMessage()` 로그 후 null) → `plan()` → Skip 이면 메시지만 로그 · Write 면 `writeHrLogSettings(current, enabled = true, intervalMinutes = target)`(extra 4B echo) → 실패 시 `writeFailedMessage()` → 성공 시 350ms(`REQUEST_GAP_MS`) 뒤 `readHrLogSettings()` 재조회 → `after.enabled && after.intervalMinutes == target` 이면 `appliedMessage`(`0x16 심박 간격: 30분 → 5분 반영 확인`), 다르면 `mismatchMessage`, 재조회 응답 없으면 `confirmUnavailableMessage`. 전체를 `try/catch`(`CancellationException` 은 재던짐)로 감싸 어떤 실패도 로그만 남기고 `0x15`·나머지 이력 동기화를 막지 않는다. `0x15` 가 `NoData`(0xFF)면 `statusAfterNoData(hrLogSettings)` 로 최종 상태 한 줄 안내(구 `diagnoseHrLogSettings` 대체 — v8.6 처럼 0x15가 없을 때만 0x16을 읽던 것을 **매 동기화마다** 확인·적용으로 바꿈).
  - **UI (`activity_main.xml` · `MainActivity`)**: `알람` 탭 3-1 `링 저장 이력 동기화` 안, `switchHistoryHr` 바로 아래 — `tvHrLogIntervalLabel`(`밤사이 심박 기록 간격 (0x16)`) · `spHrLogInterval`(Spinner, `HrLogIntervalChoice.labels()` = `5분/10분/30분/링 값 유지`, `setSelection(indexOf(prefs.hrLogIntervalChoice), false)` — 기본 5분이 0번 자리) · `tvHrLogIntervalNote`(`NOTE_TEXT`). 코드가 라벨·안내 문구를 정책 상수에서 채워 문구가 테스트와 1:1. 선택 변경 시 `prefs.hrLogIntervalChoice` 저장 + 로그 `설정: 밤사이 심박 기록 간격(0x16) = <라벨> — 다음 링 연결·동기화 때 반영`(초기 바인딩 콜백은 값이 같아 무시). `진단 · 테스트` 탭·기존 뷰 ID·RAW 스트림 토글·웨지 경고는 그대로.
  - **v8.7/v8.8 유지 확인**: 2탭(`알람` / `진단 · 테스트`) · RAW 스트림 기본 OFF · 슬라이딩 창 지속 판정(최근 2분 4구간) · 기상 창 5~60분 · 알람별 `outputMode` — 이번 버전에서 손대지 않았다.

---

## 13. 검증한 것 / 아직 확인하지 못한 것

**이 환경에서 확인한 것 (v9.0)**

- **탭 정책** — `V90TabRefactorTest` 16개 추가 · `V87MainTabTest` 8개 갱신(총 **383개** 통과, 실패 0): 탭 `알람`(0) · `설정 · 권한`(1) 2개 · 기본 탭 `ALARM` · `fromPosition` 범위 밖 → 알람 · 옛 이름 `DIAGNOSTICS` → `SETTINGS` 로 이어 열기 · `stateName` 왕복 · `showsSettings`(알람=false, 설정=true).
- **접힌 `진단 · 테스트` 섹션** — `DiagnosticsSectionPolicy.DEFAULT_EXPANDED = false` · `restoredExpanded(null)=false` · `toggled` 왕복 · 헤더 문구 `진단 · 테스트  ▸ 펼치기` / `▾ 접기` · 요약 문구에 `RAW 스트림`·`기본 OFF`·`로그 보기` · Bundle 키 `main_diagnostics_expanded`.
- **`알람` 탭 경고 배너** — `AlarmTabWarningPolicy`: 다 갖춰지면 사유 0개·배너 숨김(문구 `""`) · 블루투스/알림/정확한 알람/전체 화면 알림 권한 부족 · R10 주소 미설정 · RAW 스트림 경고 각각과 6개 동시(순서 고정, 줄바꿈 없음, `⚠ … — 눌러서 '설정 · 권한'으로`).
- **레이아웃·컴파일** — `activity_main.xml`: `TabLayout(tabLayoutMain)` 2탭(`알람`, `설정 · 권한`) · `containerAlarmTab`(경고 배너 `tvAlarmTabWarning` · 다음 알람 `tvNextAlarm` · `+ 알람 추가` · 알람 목록 · 기본 출력 방식) · `containerSettingsTab`(권한 · R10 · 헬스/Health Connect · 3-1 이력 동기화+0x16 간격 · 4 알람 연결 동작 · 5 현재 상태) · `tvDiagnosticsHeader`/`tvDiagnosticsSummary`/`containerDiagnostics`(기본 gone). v8.7~v8.9 뷰 ID 전부 유지 · `gradle test assembleDebug --no-daemon` 성공.
- **로컬 빌드·단위 테스트**: JDK 17 + Android SDK platform 35 / build-tools 35.0.0 + Gradle 8.10.2 로 `gradle test assembleDebug` → **단위 테스트 383개 통과(실패 0)** (debug·release 동일 — v8.9 367 + `V90TabRefactorTest` 16) · `aapt2 dump badging` → `versionCode 19`, `versionName 9.0` · 영구 로컬 디버그 키스토어로 서명(인증서 SHA-256 `52b1829f…`).
- **개인정보 정리** — 실제 R10 MAC 주소를 저장소 전체에서 제거(예시 `AA:BB:CC:DD:EE:FF` 로 교체) · 공개 저장소 `Rims0n/colmi-r10-smart-alarm` 은 **히스토리 없는 단일 초기 커밋**으로 올렸고 키스토어·`local.properties`·개인 정보 0건.

**이 환경에서 확인한 것 (v8.9)**

- **선택지·기본값** — `V89HrLogIntervalSelectorTest` 13개(총 367개): `HrLogIntervalChoice.DEFAULT = FIVE`(5분) · `fromStoredName(null/빈 값/공백/SEVEN/five/`TEN `/KEEP_MINUTES)` 전부 5분 · 모든 선택지 이름 왕복 · 키 `hr_log_interval_choice` · 순서 `5분/10분/30분/링 값 유지` · `fromMinutes` 5/10/30 만 · 위치 왕복·범위 밖 5분.
- **판정** — 꺼짐→쓰기(같은 간격 `OFF_TO_ON`, 다르면 `OFF_AND_INTERVAL`) · 켜짐+불일치 `INTERVAL_CHANGE` · 켜짐+일치 `ALREADY_MATCHES` 생략 · `링 값 유지`+켜짐 `KEEP_ENABLED` 생략(간격 0/5/10/30/60/255 모두) · `링 값 유지`+꺼짐 `KEEP_OFF_TO_ON`(30 그대로 · 0/4→10 · 5→5).
- **패킷** — `hrLogSettingsWritePacket` 5분 `16 02 01 05 05 00 00 01 … 24` · 10분 `… 0a … 29` · 30분 `… 1e … 3d` 체크섬 통과 · extra 4B echo · `parseHrLogSettings` 왕복 · 원본 설정 불변.
- **문구** — `0x16 심박 간격: 30분 → 5분 반영 확인` · `꺼짐·30분 → 켜짐·5분 반영 확인` · `꺼짐 → 켜짐 · 5분 반영 확인` · 불일치 `0x16 심박 간격: 30분 → 5분 요청 · 재조회 30분(켜짐) — 링이 반영하지 않았습니다` · 쓰기 실패 · 재조회 응답 없음 · 0x16 응답 없음 · 0x15 없음 상태.
- **실기 2026-12-29 아침 시나리오** — 켜짐·30분·extra `05 00 00 01` + 기본 5분 → `30분 → 5분 쓰기` → 패킷 `16 02 01 05 05 00 00 01 00 00 00 00 00 00 00 24` → 링 5분 보고 → `30분 → 5분 반영 확인` → 다음 동기화 생략 → 10분 선택 시 `5분 → 10분 쓰기`.
- **레이아웃·컴파일** — `activity_main.xml` `알람` 탭 3-1 `switchHistoryHr` 아래에 `tvHrLogIntervalLabel` · `spHrLogInterval`(Spinner) · `tvHrLogIntervalNote` 추가, `MainActivity` `findViewById`·어댑터·선택 리스너 1:1 대응 · `gradle test assembleDebug` 성공.
- **로컬 빌드·단위 테스트**: JDK 17(Temurin 17.0.21.1) + Android SDK platform 35 / build-tools 35.0.0 + Gradle 8.10.2 로 `gradle test assembleDebug` → **단위 테스트 367개 통과(실패 0)** (debug·release 동일 — v8.8 354 + `V89HrLogIntervalSelectorTest` 13) · `aapt2 dump badging` → `versionCode 18`, `versionName 8.9`.
- **v8.9 빌드·단위 테스트 (CI)**: 코드 커밋 **`c745c91`** → GitHub Actions **Build Debug APK** 실행 `success` (https://github.com/Rims0n/colmi-r10-sleep-bridge/actions/runs/52398030319, `gradle test assembleDebug`, 재시도 0회, job `build` 성공, 22:21:04Z → 22:24:27Z 약 3분 20초, `BUILD SUCCESSFUL in 2m 18s`) — CI 산출물은 테스트·빌드 검증용(일회용 키)이며, **최종 배포 APK는 같은 소스를 로컬에서 `gradle assembleDebug` 로 빌드해 영구 디버그 키스토어로 서명한 것**입니다.
- **v8.9 APK(최종)**: `/workspace/downloads/colmi-r10-sleep-bridge-debug-v8.9.apk` · **8,202,926 bytes** · SHA256 `72edb6c7889d34fb1bfec7b9b0ba5fa647ef69000d37394556bdab9f2a59010a` · zip 무결성 정상(`testzip()` None) · `zipalign -c 4` 통과
  - apksigner: 패키지 `com.colmir10.sleepbridge` · **versionCode 18 / versionName 8.9** · minSdk 26 / targetSdk 35 · 앱 라벨 `콜미 R10 스마트 알람` · 서명 v2(`apksigner verify` 통과) · 서명 인증서 SHA-256 **`52b1829f1fb522d3791c0720229e64b0d96f86d9037cf94ab3f2d9ae16a1567b`** (SHA-1 `ad59f027ba529f356e6b4370881623d40fac23cd`) — **v8.8 과 동일한 영구 로컬 디버그 키스토어 `/workspace/.android/debug.keystore`(별칭 `androiddebugkey`)** 로 서명 → **v8.8 위에 덮어쓰기 설치 가능**.
  - 권한 목록은 v8.8 APK 와 **완전히 동일**(`aapt2 dump permissions` diff 0줄)
  - dex/resources: `밤사이 심박 기록 간격 (0x16)` · `spHrLogInterval` · `tvHrLogIntervalNote` · `hr_log_interval_choice` · `HrLogIntervalPolicy` · `HrLogIntervalChoice` · `0x16 심박 간격` · `반영 확인` · `기본 5분 · 5분 = 하루 288개` · `링 값 유지` 문자열 확인
- **`.github/workflows/build-apk.yml` diff 0줄**, 패키지명 `com.colmir10.sleepbridge` 유지.

**이 환경에서 확인한 것 (v8.8)**

- **실기 로그 재현** — `V88PersistenceAndWindowTest` 11개(총 354개): 25분 창·목표 06:25 · 기준선(움직임 0.10 · 심박 56)에서 `06:23:30` σ3축 5.474 · ΔHR +2.0 → `score=0.55 (M=1.00, ΔHR=+2.0, 교호작용=+0.10)` > 임계 0.4208 → `보류: 점수 초과·지속 부족 (최근 2분 1/2회)` · `06:24:00` σ 0.10 → `score=0.05`(연속 0 · 창에는 1회 남음) · `06:24:30` σ3축 0.661 · ΔHR +2.0 → `score=0.55` > 0.4153 → **`최근 2분 2/2회 — 기상 발동`** · `PERSISTENCE`. 고립된 초과 1회는 발동 안 함(4구간 잠잠 후 `recentHits` 0으로 밀려남, 다시 고립된 초과도 보류, 다음 구간 초과에서 [miss, miss, hit, hit]=2회로 발동). `[hit, miss, miss, hit]` 도 발동 · `resetConsecutive()` · 창 밖 구간 초기화 확인.
- **창 길이** — `WINDOW_OPTIONS` 5~60분 5분 간격 12개(기존 15/25/30/45 포함) · `sanitizeWindowMinutes` 경계(4/61/0/−15 → 25, 5/20/60 유지) · `windowChoicesFor(22)` 22 유지 · 코덱이 12개 값 + 22 왕복, v8.7 의 v1/v2 저장 줄(창 25/45/30) 그대로 읽힘, 범위 밖 99 → 25 · `AlarmPlanMath.windowStartMs(target, 5/25/60)` · `windowNoteText`(06:00~06:25 50구간 · 05:25~06:25 120구간 · 23:35~00:20 90구간).
- **레이아웃·컴파일** — `dialog_alarm_edit.xml` 의 `rgEditWindow`/`rbEditWindow*` 를 `spEditWindow`(Spinner) + `tvAlarmEditWindowNote` 로 교체, `MainActivity` 의 `findViewById`·저장 경로 1:1 대응 · `gradle test assembleDebug` 성공.
- **로컬 빌드·단위 테스트**: JDK 17(Temurin 17.0.21.1) + Android SDK platform 35 / build-tools 35.0.0 + Gradle 8.10.2 로 `gradle test assembleDebug` → **단위 테스트 354개 통과(실패 0)** (v8.7 343 + `V88PersistenceAndWindowTest` 11) · `aapt2 dump badging` → `versionCode 17`, `versionName 8.8`.
- **v8.8 빌드·단위 테스트 (CI)**: 코드 커밋 **`1e71e9e`** → GitHub Actions **Build Debug APK** 실행 `success` (https://github.com/Rims0n/colmi-r10-sleep-bridge/actions/runs/52391630051, `gradle test assembleDebug`, 재시도 0회, job `build` 성공, 21:42:14Z → 21:46:06Z 약 4분, `BUILD SUCCESSFUL in 1m 11s`) — CI 산출물은 테스트·빌드 검증용(일회용 키)이며, **최종 배포 APK는 같은 소스를 로컬에서 `gradle assembleDebug` 로 빌드해 영구 디버그 키스토어로 서명한 것**입니다.
- **v8.8 APK(최종)**: `/workspace/downloads/colmi-r10-sleep-bridge-debug-v8.8.apk` · **8,195,630 bytes** · SHA256 `6401f906e946a17e8d82a8bfebdb68b88e3945fec3a2752e62bfe58eae87073d` · zip 무결성 정상(`testzip()` None) · `zipalign -c 4` 통과
  - apksigner: 패키지 `com.colmir10.sleepbridge` · **versionCode 17 / versionName 8.8** · minSdk 26 / targetSdk 35 · 앱 라벨 `콜미 R10 스마트 알람` · 서명 v2(`apksigner verify` 통과) · 서명 인증서 SHA-256 **`52b1829f1fb522d3791c0720229e64b0d96f86d9037cf94ab3f2d9ae16a1567b`** (SHA-1 `ad59f027ba529f356e6b4370881623d40fac23cd`) — **v8.7 과 동일한 영구 로컬 디버그 키스토어 `/workspace/.android/debug.keystore`(별칭 `androiddebugkey`)** 로 서명 → **v8.7 위에 덮어쓰기 설치 가능**.
  - 권한 목록은 v8.7 APK 와 **완전히 동일**(`aapt2 dump permissions` diff 0줄)
  - dex/resources: `최근 2분 1/2회` 문구 · `spEditWindow` · `tvAlarmEditWindowNote` · `기상 창 길이 (얼마나 일찍 깨울 수 있는가 · 5~60분)` · `최근 2분` 문자열 확인
- **`.github/workflows/build-apk.yml` diff 0줄**, 패키지명 `com.colmir10.sleepbridge` 유지.

**이 환경에서 확인한 것 (v8.7)**

- **탭 정책** — `V87MainTabTest` 8개: 기본 탭 `알람`(position 0) · `진단 · 테스트`(position 1) · 범위 밖 위치(−1/2/99)→알람 · `stateName`/`fromStoredName` 왕복 · null/빈 값/알 수 없는 이름→알람 · `showsDiagnostics` · 저장 키 `main_selected_tab`.
- **RAW 스트림 기본 OFF** — `RawStreamPolicy.DEFAULT_RAW_STREAM_ENABLED == false` · `RawStreamPrefs()` = `rawStreamEnabled=false, hrWithRaw=true` · 기본 prefs 에서 `modeFor(true, ...)` = `POLL_ONLY` · `nextStep(POLL_ONLY, …)` = `POLL` · `hrScheduledInWindow(false, true)=true` (창 안 2분 주기 심박 유지) · RAW 를 직접 켰을 때의 `HR_THEN_RAW`/`RAW_ONLY`/`POLL_ONLY(창 전)` 동작은 v8.6 과 동일.
- **레이아웃·컴파일** — `activity_main.xml` 을 TabLayout(`tabLayoutMain`: `알람`, `진단 · 테스트`) + `containerAlarmTab`/`containerDiagnosticsTab` 2컨테이너로 재구성 · 기존 뷰 ID 전부 유지(MainActivity `findViewById` 와 1:1) · `processDebugResources`/`compileDebugKotlin` 성공.
- **로컬 빌드·단위 테스트**: JDK 17(Temurin 17.0.21.1) + Android SDK platform 35 / build-tools 35.0.0 + Gradle 8.10.2 로 `gradle test assembleDebug` → **단위 테스트 343개 통과(실패 0)** (debug·release 둘 다 343 — v8.6 335 + `V87MainTabTest` 8) · `app-debug.apk` 생성 확인(`aapt2 dump badging` → `versionCode 16`, `versionName 8.7`).
- **v8.7 빌드·단위 테스트 (CI)**: 코드 커밋 **`fa8e39c`** → GitHub Actions **Build Debug APK** 실행 `success` (https://github.com/Rims0n/colmi-r10-sleep-bridge/actions/runs/52325230268, `gradle test assembleDebug`, 재시도 0회, job `build` 성공, 15:23:33Z → 15:25:34Z 약 2분) — CI 산출물은 테스트·빌드 검증용(일회용 키)이며, **최종 배포 APK는 같은 소스를 로컬에서 `gradle assembleDebug` 로 빌드해 영구 디버그 키스토어로 서명한 것**입니다.
- **v8.7 APK(최종)**: `/workspace/downloads/colmi-r10-sleep-bridge-debug-v8.7.apk` · **8,192,874 bytes** · SHA256 `ed89b02a4abc4b138147299e8ce771669591214579e00767925ef65c4c27d532` · zip 무결성 정상(`testzip()` None) · `zipalign -c 4` 통과
  - apksigner: 패키지 `com.colmir10.sleepbridge` · **versionCode 16 / versionName 8.7** · minSdk 26 / targetSdk 35 · 앱 라벨 `콜미 R10 스마트 알람` · 서명 v2(`apksigner verify` 통과) · 서명 인증서 SHA-256 **`52b1829f1fb522d3791c0720229e64b0d96f86d9037cf94ab3f2d9ae16a1567b`** (SHA-1 `ad59f027ba529f356e6b4370881623d40fac23cd`) — **v8.6 과 동일한 영구 로컬 디버그 키스토어 `/workspace/.android/debug.keystore`(별칭 `androiddebugkey`)** 로 서명 → **v8.6 위에 덮어쓰기 설치 가능**.
  - 권한 목록은 v8.6 APK 와 **완전히 동일**(`aapt2 dump permissions` diff 0줄)
  - dex/resources: `MainTab` · `MainTabPolicy` · `tabLayoutMain` · `containerAlarmTab` · `containerDiagnosticsTab` · `tvRawStreamStateNote` · `main_selected_tab` · `showsDiagnostics` · `fromStoredName` · `7. 실험적 기능 — RAW 스트림` · `진단 · 테스트` · `심박수도 같이 보기 (기본 ON)` 문자열 존재 확인
- **`.github/workflows/build-apk.yml` diff 0줄**, 패키지명 `com.colmir10.sleepbridge` 유지.

**이 환경에서 확인한 것 (v8.6)**

- **프로토콜 패킷** — `A1 04 04`(`a1 04 04 … a9`) · 참고 상수 `A1 02`(`… a3`) · 재부팅 `08 01`(`08 01 … 09`) 이 각각 ha-colmi-ble/orviwan 근거와 바이트 단위로 일치, 체크섬 통과 — 단위 테스트 확인.
- **순서·가드 정책** — `RawStreamPolicy` 단위 테스트: HR_THEN_RAW → HR 1회 → START_RAW → STREAM_RAW(RAW 중 HR 단계로 돌아가지 않음) · RAW_ONLY 는 HR 단계 없음 · 폴백은 POLL · `canStartHrSession(rawActive=true)=false` · `hrScheduledInWindow` 는 RAW OFF+체크 ON일 때만 · 타임아웃 경계(6초/30초/10초) · 기본값(RAW ON·체크 ON) · pref 키.
- **RAW → 움직임 지표** — ha-colmi-ble 실제 R10 RAW 캡처(`testdata/r10-variant-orviwan.jsonl`) `A1 0x03` 24샘플(1 Hz)을 파서→`EpochAccumulator`→`SmartAlarmEngine` 에 넣으면 24샘플·σ3축 5.536·고유 22·M=1.0·score 0.40, 3구간 지속으로 `PERSISTENCE` 트리거. 같은 패킷 30번(단발 폴링 고정값)은 σ 0·M 0·트리거 없음.
- **0x16 심박 로그 설정** — ha-colmi-ble 예제 패킷 파싱(켜짐/꺼짐·간격·extra 4B) · read-modify-write 쓰기 패킷(extra echo · 켜짐=1 · 보수적 간격 10분) 단위 테스트 확인.
- **로컬 빌드·단위 테스트**: JDK 17(Temurin 17.0.21.1) + Android SDK platform 35 / build-tools 35.0.0 + Gradle 8.10.2 로 `gradle test assembleDebug` → **단위 테스트 335개 통과(실패 0)** (debug·release 둘 다 335 — v8.5 317 + `V86RawStreamTest` 18) · `app-debug.apk` 생성 확인(`aapt2 dump badging` → `versionCode 15`, `versionName 8.6`).
- **v8.6 빌드·단위 테스트 (CI)**: 코드 커밋 **`128d0e0`** → GitHub Actions **Build Debug APK** 실행 `success` (https://github.com/Rims0n/colmi-r10-sleep-bridge/actions/runs/52183037107, `gradle test assembleDebug`, 재시도 0회, job `build` 성공, 22:43:49Z → 22:46:47Z 약 3분) — CI 산출물은 테스트·빌드 검증용(일회용 키)이며, **최종 배포 APK는 같은 소스를 로컬에서 `gradle assembleDebug` 로 빌드해 영구 디버그 키스토어로 서명한 것**입니다.
- **v8.6 APK(최종)**: `/workspace/downloads/colmi-r10-sleep-bridge-debug-v8.6.apk` · **8,189,070 bytes** · SHA256 `363ea06f7a6efdedbe26a2b3a5f9733cfaa1cf26469b78c118b9094dc78d2979` · zip 무결성 정상(`testzip()` None) · `zipalign -c 4` 통과
  - apksigner: 패키지 `com.colmir10.sleepbridge` · **versionCode 15 / versionName 8.6** · minSdk 26 / targetSdk 35 · 앱 라벨 `콜미 R10 스마트 알람` · 서명 v2(`apksigner verify` 통과) · 서명 인증서 SHA-256 **`52b1829f1fb522d3791c0720229e64b0d96f86d9037cf94ab3f2d9ae16a1567b`** (SHA-1 `ad59f027ba529f356e6b4370881623d40fac23cd`) — **v8.5 와 동일한 영구 로컬 디버그 키스토어 `/workspace/.android/debug.keystore`(별칭 `androiddebugkey`)** 로 서명 → **v8.5 위에 덮어쓰기 설치 가능**.
  - 권한 목록은 v8.5 APK 와 **완전히 동일**(`aapt2 dump permissions` diff 0줄)
  - dex: `RawStreamPolicy` · `WakeMotionStep` · `HR_THEN_RAW` · `startRawStream` · `stopRawStreamBestEffort` · `REBOOT_PACKET` · `HR_LOG_SETTINGS` · `switchRawStream` · `cbHrWithRaw` · `btnRawStreamTest` · `tvRawWedgeNotice` · `raw_stream_enabled` · `hr_with_raw` · `RAW 스트림 10초 테스트` · `심박수도 같이 보기` · `RAW 스트림 정지 시도` · `심박 로그 설정` 문자열 존재 확인
- **`.github/workflows/build-apk.yml` diff 0줄**, 패키지명 `com.colmir10.sleepbridge` 유지. `0xA1 0x04` 는 정보 “실험적 · 사용자 토글(기본 ON)”으로 바뀌었고 `A1 02` 는 상수만 두고 미전송.

**이 환경에서 확인한 것 (v8.5)**

- **심박 0x9E 회신** — 실기 로그의 `기타 4` 가 20초 동안 4초마다 보낸 `0x1E 0x03` 조회 4번에 대한 `0x9E` 회신 4개와 정확히 일치합니다(`RealtimeFrameTrace` 가 이제 `0x9E` 를 `0x1E/0x9E` 로 세고 회신 hex 를 남김). `parseRealtimeHr` 는 `0x1E`/`0x9E` 모두 byte[1] BPM 을 읽고 `0xEE` 는 0 으로 처리합니다. `0x69` 스트림의 byte[3] BPM 이 항상 0 인 펌웨어라는 근거는 openring `realTimeHr.ts` 주석, 회신 바이트 `0x9E`/`0xEE`·1초 keepalive 근거는 lukr-99 `RingBle.kt` 입니다.
- **심박 정책** — `HrQueryPolicy`(1.5초 뒤 첫 조회, 1초 간격, 값이 들어와도 3개까지 조회) · `HrMeasurePolicy` 35초 × 1회 · `69 01 00` 6초 무응답 재시도 · `RealtimeFrameTrace` 새 요약 형식 단위 테스트로 확인.
- **가속도 고정 진단** — `AccelResponseTrace`(첫 2개 원본 hex·고유 수·기타 subtype) · `RingPoller` 로그 · `accelDiagnosticLine` 고정 문구 단위 테스트로 확인. ha-colmi-ble R10 캡처 `testdata/r10-variant-orviwan.jsonl` 의 `A1 0x03` 패킷 2개를 기존 파서로 풀면 서로 다른 ~1g 샘플(σ>0·고유 2개)이 나와 파서 레이아웃이 정상임도 확인했습니다.
- **로컬 빌드·단위 테스트**: JDK 17(Temurin 17.0.21.1) + Android SDK platform 35 / build-tools 35.0.0 + Gradle 8.10.2 로 `gradle test assembleDebug` → **단위 테스트 317개 통과(실패 0)** (debug·release 각각 317 — v8.4 307 + `V85ProtocolFixesTest` 8 + `ColmiHealthProtocolTest` 1 + `HrMeasurePolicyTest` 1) · `app-debug.apk` 생성 확인(`aapt2 dump badging` → `versionCode 14`, `versionName 8.5`)
- **v8.5 빌드·단위 테스트 (CI)**: 코드 커밋 **`c78aeff`** → GitHub Actions **Build Debug APK** 실행 `success` (https://github.com/Rims0n/colmi-r10-sleep-bridge/actions/runs/52176413080, `gradle test assembleDebug`, 재시도 0회, `BUILD SUCCESSFUL in 1m 31s`) — CI 산출물은 테스트·빌드 검증용(일회용 키 인증서 `c1d48d99…`)이며, **최종 배포 APK는 같은 소스를 로컬에서 `gradle assembleDebug` 로 빌드해 영구 디버그 키스토어로 서명한 것**입니다(빌드 산출물 크기 동일 8,160,126 bytes).
- **v8.5 APK(최종)**: `/workspace/downloads/colmi-r10-sleep-bridge-debug-v8.5.apk` · **8,160,126 bytes** · SHA256 `63a84c29227d220d38ba31abf95984f30ab26fae57fb35f8a495bd4fdc869fa4` · zip 무결성 정상(`testzip()` None) · `zipalign -c 4` 통과
  - apksigner: 패키지 `com.colmir10.sleepbridge` · **versionCode 14 / versionName 8.5** · minSdk 26 / targetSdk 35 · 앱 라벨 `콜미 R10 스마트 알람` · 서명 v2(`apksigner verify` 통과) · 서명 인증서 SHA-256 **`52b1829f1fb522d3791c0720229e64b0d96f86d9037cf94ab3f2d9ae16a1567b`** (SHA-1 `ad59f027ba529f356e6b4370881623d40fac23cd`) — **v8.4 와 동일한 영구 로컬 디버그 키스토어 `/workspace/.android/debug.keystore`(별칭 `androiddebugkey`)** 로 서명 → **v8.4 위에 덮어쓰기 설치 가능**.
  - 권한 목록은 v8.4 APK 와 **완전히 동일**(`aapt2 dump permissions` diff 0줄)
  - dex/resources: `AccelResponseTrace` · `HrQueryPolicy` · `CMD_REALTIME_HR_REPLY` · `RT_HR_START_VENDOR` · `btnQuickSensorDiag` · `tvQuickDiagResult` · `빠른 원시 진단` · `0xA1 0x03 원본 응답` · `0x1E/0x9E` · `센서 고정(0xA1 0x03 캐시값)` 존재 확인
- **`.github/workflows/build-apk.yml` diff 0줄**, `0xA1 0x04` / `0x69` type 13 제외 유지(가속도 RAW 스트림 자동 시작 없음), 패키지명 `com.colmir10.sleepbridge` 유지
- **v8.4 요약 (이전 버전에서 확인)** — 알람별 출력 방식(소리/진동/둘 다) · 코덱 v2/v1 호환 · 카드 배지·편집 3-way 라디오 · 스누즈 보존 · CI run `52128023013` 성공 · v8.4 APK SHA256 `36fca163…` (같은 영구 키 `52b1829f…`)
- **v8.3 요약 (이전 버전에서 확인)** — 공통 출력 방식(소리/진동/둘 다) 3-way 라디오 · `alarm_output_mode` 키 · `AlarmRinger.start(soundUri, mode)` 로 모든 경로 적용 · 진동 `USAGE_ALARM` · v8.3 CI run `52125265847` 성공.
- **v8.2 요약 (이전 버전에서 확인)** — 실기 로그의 `M=0.00`·`심박: 값 없음` 원인을 고친 3축 σ 활동도 · 가속도 진단 줄 · 심박 20초 × 2회 시도. v1~v8.1 실기 확인: v2 실물 R10 60초 폴링 7.1 Hz, v3 배터리·심박·SpO2·걸음, v4 수면 이력 → Health Connect → 삼성 헬스, v6 첫 실전 성공, v8.1 실기(2026-12-27 10:11) 잠금·화면 꺼짐 상태 백업 알람 정각 울림 + 기상 완료 자동 이력 동기화 성공

**아직 확인하지 못한 것 (솔직한 한계)**

- **v8.9 실기 확인 필요** — 이 환경에는 폰·링이 없어 화면을 실제로 띄울 수 없으므로 아래는 실제 기기에서 확인해야 합니다:
  1. **선택기 표시** — `알람` 탭 3-1 `링 저장 이력 동기화` 의 `심박 이력 → HeartRateRecord` 스위치 아래에 `밤사이 심박 기록 간격 (0x16)` 드롭다운이 보이고 **`5분`** 이 선택돼 있는지, 펼치면 `5분 / 10분 / 30분 / 링 값 유지` 4개가 나오는지, 안내 줄 `기본 5분 · 5분 = 하루 288개 · 10분 = 144개 · 30분 = 48개 / 다음 링 연결·동기화 때 반영` 이 보이는지.
  2. **5분 선택 후 첫 동기화** — `5분` 그대로(또는 다른 값으로 바꾼 뒤) `링 이력 동기화` 를 눌러 로그에 `심박 로그 설정(0x16) 확인: 16 01 …` → `심박 로그 설정(0x16): 30분 → 5분 쓰기` → `0x16 심박 간격: 30분 → 5분 반영 확인` 이 찍히는지. 링이 간격 변경을 거부하면 `… 재조회 30분(켜짐) — 링이 반영하지 않았습니다` 가 찍히고 나머지 이력 동기화는 그대로 끝나는지.
  3. **두 번째 동기화는 생략** — 바로 다시 `링 이력 동기화` 를 누르면 `심박 로그 설정(0x16): 기록 켜짐 · 간격 5분 — 원하는 값이라 쓰기 생략` 이 찍히는지(불필요한 쓰기 없음). `링 값 유지` 로 바꾸면 `… '링 값 유지' 선택이라 그대로 둠 (쓰기 생략)`.
  4. **다음 날 `0x15` 결과** — 5분 간격으로 바뀐 뒤 다음 아침 `심박 이력: 슬롯 N개 중 값 N개 (간격 5분)` 의 개수가 30분 간격(6시간 13개)의 약 6배(6시간 73개)로 늘고, 같은 수면 시간의 링 배터리 소모가 눈에 띄게 늘지 않는지. `0x15` 매핑·Health Connect 기록(`심박 이력: 유효 샘플 …`)이 그대로 동작하는지.
- **v8.8 실기 확인 필요** — 이 환경에는 폰·링이 없어 화면을 실제로 띄울 수 없으므로 아래는 실제 기기에서 확인해야 합니다:
  1. **기상 창 길이 드롭다운** — 알람 카드 → 편집 → `기상 창 길이 (얼마나 일찍 깨울 수 있는가 · 5~60분)` 이 `Spinner` 로 보이고 `15분/25분/30분/45분` 등 5~60분 12개가 열리는지, 고르면 아래 안내 줄이 `창 40분 — 05:45~06:25 사이에 … · 30초 평가 80구간` 처럼 바뀌는지, 저장 뒤 카드의 `창 40분 · 보통 · 스누즈 5분` · 다음 알람의 `창 05:45~06:25` 에 반영되는지.
  2. **기존 알람 값 보존** — v8.7 에서 쓰던 알람(창 25분 등)이 편집 화면에서 그대로 선택돼 있고, 덮어쓰기 설치 뒤 설정(링 MAC · 알람 목록 · 토글 · 권한)이 그대로인지.
  3. **슬라이딩 창 로그** — 다음 아침 로그에 `보류: 점수 초과·지속 부족 (최근 2분 1/2회) …` → 한 구간 잠잠(`score=… < 임계`) → 다음 초과에서 `… → 기상 트리거 (최근 2분 2/2회 — 기상 발동)` 이 찍히고 실제로 울리는지(예전에는 1/2 → 0/2 → 1/2 → 백업 알람이었음).
- **v8.7 실기 확인 필요** — 이 환경에는 폰·링이 없어 화면을 실제로 띄울 수 없으므로 아래는 실제 기기에서 확인해야 합니다:
  1. **탭 표시** — 앱을 열면 맨 위 **`알람` / `진단 · 테스트`** 탭이 보이고 기본은 `알람` 인지, `진단 · 테스트` 탭에 `5. 알람 화면 · 소리 테스트` · `6. 진단` 3버튼 · `7. 실험적 기능 — RAW 스트림` 토글(꺼짐) · 최근 기상 검증 · `로그 보기` 가 보이는지.
  2. **탭 전환 상태 유지** — `빠른 원시 진단` 등을 돌리는 중에 `알람` 탭으로 갔다 와도 결과·진행이 그대로인지, 알람 목록·스위치·입력값이 유지되는지.
  3. **RAW 스트림 기본 OFF** — v8.6 에서 RAW 를 OFF 로 꺼 둔 폰이면 그대로 OFF, 새 설치(저장값 없음)도 OFF — `진단 · 테스트` 탭 토글이 꺼져 있고, 밤 감시 로그가 `RAW 스트림 OFF(0xA1 0x03 단발 폴링 · 심박 2분 주기)` 로 찍히는지.
  4. **하룻밤 정상 동작** — RAW OFF 상태에서 기상 창 안 `0xA1 0x03` 단발 폴링 + 2분 주기 `0x69` 심박(0x9E 회신)이 돌고, 기상 완료 뒤 자동 이력 동기화가 정상인지(링이 멈추지 않는지).
- **v8.6 실기 확인 필요** — 이 환경에는 폰·링이 없어 아래는 실제 기기에서 확인해야 합니다:
  1. **`RAW 스트림 10초 테스트`** (`6. 진단`) — 연결 뒤 `RAW 스트림: 샘플 N개 · σ3축 … · 고유 N개` 가 나오는지(샘플이 1 Hz로 여러 개 · 고유 수 > 1 · σ3축 > 0.08 이면 실시간 값이 살아 있는 것), `A1 패킷: … 기타 subtype … [0x01 … | 0x02 … | 0x05 …]` 로 `A1 01/02/05` 가 같이 오는지, 끝난 뒤 `RAW 스트림 정지(재부팅 08 01) 전송 완료` 로그와 링이 다시 붙는지. **R10 펌웨어가 `08 01` 재부팅을 받아 스트림을 실제로 끄는지는 ha-colmi-ble 코드 설계 근거만 있고 이 R10 실기 확인은 아직 없습니다** — 링이 안 붙으면 충전기에 잠깐 올렸다 떼면 리셋됩니다.
  2. **기상 창 RAW 스트림** — `[스마트 알람] RAW 순서: 창 시작 심박 1회 측정 … → 정지 후 RAW 스트림 시작` → `RAW 스트림 첫 샘플 수신 … 창 끝까지 연속 유지` → 30초마다 `RAW 스트림: 샘플 … · σ3축 … · 고유 …` → 창 안 점수가 `M>0` 으로 움직이고 얕은 잠 트리거가 실제로 나는지. 링이 `A1 04 04` 에 아예 푸시하지 않으면 6초 뒤 폴백 로그가 나고 30초 구간은 기존 단발 폴링으로 이어집니다.
  3. **기상 완료 자동 동기화 → RAW 정지 순서** — `[자동 동기화] 완료 …` 뒤에 `RAW 스트림 정지 시도 …` → `정지(재부팅 08 01) 전송 완료` 가 찍히는지, 동기화가 먼저 성공하는지. 실패 시 메인 화면 빨간 경고와 알람 화면 문구가 뜨는지.
  4. **`0x16` 심박 로그 설정** — 로그에 `심박 로그 설정(0x16) 확인: 16 01 …` → 응답 hex 가 찍히는지. `기록 꺼짐` 이면 켜기 뒤 `기록 켜짐 확인 · 간격 N분` 이 뜨고 다음 날 아침 `0x15` 에 값이 들어오는지. `0x16 응답 없음` 이면 이 펌웨어는 설정 명령에 답하지 않는 것(그러면 `0x15` 가 0xFF인 이유는 다른 것 — 수면 HR 로깅 설정을 QRing 앱에서 켰는지도 확인).
- **v8.5 실기 확인 필요** — 이 환경에는 폰·링이 없어 아래는 실제 기기에서 확인해야 합니다:
  1. **빠른 원시 진단 버튼** (`6. 진단` → `빠른 원시 진단 (가속도 8초 + 심박 35초)`) — 연결(20~40초) 뒤 결과 줄에 `가속도 진단: …` + `0xA1 원본: a1 03 … | a1 03 …` + `심박: …/… bpm` 또는 `심박: 값 없음` 이 뜨는지, 로그의 `[빠른 진단] 0xA1 0x03 원본 응답: …` · `[빠른 진단] …` 줄 확인.
  2. **심박 0x9E 회신** — 다음 실기 로그의 `심박: 값 없음` 줄에 `0x1E/0x9E N(값0 …·유효값 …·웜업 … · 회신 9e …)` 가 찍히는지. `유효값`이 있으면 `심박: … bpm` 으로 성공, 회신이 전부 `9e ee`(웜업)면 35초로도 웜업이 더 길다는 뜻(다음 로그로 판단), 회신이 아예 없으면 `0x1E` 를 받지 않는 펌웨어라는 뜻.
  3. **가속도 고정 여부** — 로그 맨 앞 `0xA1 0x03 원본 응답:` 두 패킷이 같은지, `0xA1 0x03 응답이 고정값 — …` 경고가 뜨는지. 고정값이면 R10 단발 폴링으로는 움직임 감지가 불가능하고, 살아 있는 값이면 v8.2 3축 σ 로 정상 동작합니다. (R10 RAW 스트림 `A1 04 04` 는 실시간 가속도가 오지만 **정지·HR 세션 시작 시 링 웨지** 필드 보고가 있어 자동으로 켜지 않았습니다 — 시도 여부는 사용자 결정이 필요합니다.)
  4. **스마트 알람 실제 발동** — 기상 창에서 심박과 움직임이 둘 다 잡혔을 때 `score`·`ΔHR` 이 실제로 계산되는지.
- **v8.4 잔여 확인 항목** — 알람 카드 출력 배지 · 편집 다이얼로그 3-way 라디오(진동만 안내) · 알람별 실제 발동 · 스누즈 보존 · 미리보기·10초 테스트 방식.
- **v8.3 잔여 확인 항목** — 공통 3-way 라디오의 실제 탭 감·유지, `소리`/`진동`/`둘 다` 각 모드의 실기 울림(진동 `USAGE_ALARM`, 무음/진동 모드 폰), 잠금·화면 꺼짐 상태 정각 울림.
- **v8.2 잔여 확인 항목** — 가속도 진단 줄 · 3축 σ 실분포 · v8.1 잠금화면 위 `AlarmActivity` 표시·슬라이드·알림 스누즈·Android 14+ 전체 화면 알림 권한 경고.
- **Health Connect → 삼성 헬스 반영** — HRV·체온은 삼성 헬스의 HC 동기화 목록에 없어 Health Connect 에만 남을 수 있습니다.

---

## 14. v9.0 설치 안내 (공개 저장소 = 일회용 키 / 내 폰용 = 영구 키)

### v9.0 (현재)
- **공개 저장소 `Rims0n/colmi-r10-smart-alarm` 의 Release `v9.0`** 첨부 `colmi-r10-smart-alarm-v9.0.apk` 는 **GitHub Actions가 만든 일회용 디버그 키**로 서명된 빌드입니다 — 처음 설치하는 사람은 그대로 설치하면 됩니다(이전 빌드가 있으면 한 번 제거 후 설치).
- **작성자 폰용** `/workspace/downloads/colmi-r10-smart-alarm-v9.0.apk` 는 같은 v9.0 소스를 로컬에서 `gradle assembleDebug` 로 빌드해 **영구 로컬 디버그 키스토어(`/workspace/.android/debug.keystore`, 별칭 `androiddebugkey`, 인증서 SHA-256 `52b1829f1fb522d3791c0720229e64b0d96f86d9037cf94ab3f2d9ae16a1567b`, SHA-1 `ad59f027ba529f356e6b4370881623d40fac23cd`)** 로 서명 → **v8.9 위에 그대로 덮어쓰기 설치** 가능(설정 유지).
- v9.0 바뀐 것 — 메인 2탭 **`알람` / `설정 · 권한`** · `설정 · 권한` 맨 아래 **접힌 `진단 · 테스트` 섹션(기본 접힘)** · `알람` 탭 1줄 경고 배너(누르면 `설정 · 권한` 으로 이동) · 다음 알람 한 줄(`tvNextAlarm`) · 기존 `진단 · 테스트` 탭의 버튼 전부와 `기상 창에서만 R10 연결` · `심박수도 같이 보기` 를 `설정 · 권한` 으로 이동 · 기능·저장 키·동작은 v8.9 그대로 · 테스트 383개(`V90TabRefactorTest` 16개 추가).

### v8.9 안내 (이전 버전 — 같은 영구 키)


- v8.4 부터 **최종 APK를 영구 로컬 디버그 키스토어(`/workspace/.android/debug.keystore`, 별칭 `androiddebugkey`)로 서명**합니다 — `montblanc-local-index` 앱과 같은 인증서입니다.
  - **v8.9 / v8.8 / v8.7 / v8.6 / v8.5 / v8.4(영구 키): SHA-256 `52b1829f1fb522d3791c0720229e64b0d96f86d9037cf94ab3f2d9ae16a1567b`** (SHA-1 `ad59f027ba529f356e6b4370881623d40fac23cd`)
  - v8.3(GitHub Actions 일회용 키): SHA-256 `bc3adb1150edbdbd85760366142408f0648932cfa3ebdbdf42effaffb3b29ffd` (SHA-1 `99808b3c8b2160374a24c5f48fe3c4c6777fc37d`)
- → **v8.8 위에 그대로 덮어쓰기 설치**하면 됩니다. 같은 영구 키로 서명되어 있어 기존 설정(링 MAC · 알람 목록 · 창 길이 · 출력 방식 · 토글 · 권한)이 그대로 유지됩니다. 앱을 지울 필요 없습니다.
- **v8.9 바뀐 것 — 밤사이 심박 기록 간격 선택기(0x16) 하나**:
  1. **`알람` 탭 · 3-1 링 저장 이력 동기화** 의 `심박 이력 → HeartRateRecord` 스위치 아래에 **`밤사이 심박 기록 간격 (0x16)`** 드롭다운이 생겼습니다 — **`5분` / `10분` / `30분` / `링 값 유지`**, **기본 `5분`**. 안내 줄: `기본 5분 · 5분 = 하루 288개 · 10분 = 144개 · 30분 = 48개 / 다음 링 연결·동기화 때 반영`.
  2. **반영 시점** — 선택은 저장만 하고, 다음 **`링 이력 동기화`** 또는 **기상 완료 자동 동기화** 때 링의 `0x16` 에 적용됩니다. 로그에 `심박 로그 설정(0x16): 30분 → 5분 쓰기` → `0x16 심박 간격: 30분 → 5분 반영 확인` 이 찍힙니다. 이미 그 간격이면 `… 원하는 값이라 쓰기 생략`, `링 값 유지` 는 켜져 있으면 아무것도 바꾸지 않습니다(꺼져 있을 때만 v8.6 처럼 켬).
  3. v8.8 의 슬라이딩 창 지속 판정 · 기상 창 5~60분, v8.7 의 2탭 · RAW 스트림 기본 OFF 등은 그대로입니다.
- **확인만 하면 되는 것**: 덮어쓰기 설치 → `알람` 탭 3-1 의 `밤사이 심박 기록 간격 (0x16)` 이 **`5분`** 으로 보이는지(새 설치·v8.8 에서 올라온 경우) → `링 이력 동기화` 를 눌러 로그에 `심박 로그 설정(0x16): 30분 → 5분 쓰기` → `0x16 심박 간격: 30분 → 5분 반영 확인` 이 찍히는지 → 다음 날 아침 `0x15` 심박 이력이 **5분 간격 · 개수가 약 6배**(30분 13개 → 5분이면 같은 6시간에 73개)로 들어오는지. 자세한 실기 확인 목록은 13절의 `v8.9 실기 확인 필요` 참고.
- **링이 멈췄을 때**: **충전기에 잠깐(수초) 올렸다 떼기** → 링이 리셋되어 다시 붙습니다. 그 뒤 `알람` 탭의 `링 이력 동기화` 를 눌러 수면·HRV·체온·SpO2·심박 이력을 동기화하세요.
- (참고) v8.4 를 아직 안 깔았다면: v8.3 은 일회용 키라 v8.3 → v8.4/8.5/8.6/8.7/8.8/8.9 은 한 번 제거 후 설치해야 합니다.

## 15. 버전 요약

| 버전 | versionCode | 핵심 |
|---|---|---|
| v1~v2 | 1~2 | Sleep as Android DIY 브리지 · `0xA1 0x03` 폴링 · 연결 버그 수정 |
| v3 | 3 | 배터리·실시간 심박·SpO2·걸음 + Health Connect 3권한 |
| v4 | 4 | 링 저장 이력 5종(수면·HRV·체온·SpO2 이력·심박 이력) + Health Connect 6권한 · kcal ×1000 버그 수정 |
| v5 / v5.1 | 5 / 6 | 종료 후 자동 이력 동기화 · 최소 알림 + 중복 게시 억제 |
| v6 | 7 | 스마트 알람 내장(가속도 × 심박 교호작용) · `setAlarmClock` · 전체 화면 알람 · 알람 소리 선택 · 기상 검증 |
| v7 | 8 | Sleep as Android 완전 제거(단독 앱 `콜미 R10 스마트 알람`) · 알람 화면 미리보기 + 10초 테스트 스누즈 · 전용 로그 화면 |
| v8 | 9 | 다중 알람(요일·시간별 여러 개 · 알람별 ON/OFF · 창/민감도/스누즈/소리 · 1회성 자동 OFF · 다음 알람 자동 선택) · 슬라이드 기상 완료(80%) + 작은 스누즈 알약 버튼 |
| v8.1 | 10 | 잠금·화면 꺼짐에서도 정각에 울림 — `AlarmRingingService` 포그라운드 서비스(mediaPlayback)가 소리·진동·WakeLock·fullScreenIntent 알림(스누즈/기상 완료 버튼 · 새 채널 v2 · DND 우회) 담당 · 모든 발동 경로(백업/스누즈/스마트/테스트)가 서비스 경유 · `requestDismissKeyguard` 제거 + `showOnLockScreen` · 화면 깨우기 WakeLock 8초 · Android 14+ 전체 화면 알림 경고/허용 버튼 |
| v8.2 | 11 | 실기 로그 진단 수정 — 움직임 M = 3축 가속도 벡터 σ(회전·자세 변경 포함, 잡음 바닥 0.08 유지) · 창 안 1분 가속도 진단 줄(고유 샘플 수=센서 고정 판별 · `\|a\|` 범위 · σ3축 · 최대 축변화) · 스마트 알람 심박 12초→20초 × 최대 2회 시도(0x6A 정지 후 0.8초 재시도) + 실패 시 패킷 요약 로그 |
| v8.3 | 12 | 알람 출력 방식 선택 — `소리`(SOUND_ONLY) / `진동`(VIBRATE_ONLY) / `둘 다`(SOUND_AND_VIBRATE, 기본·기존 동작 보존) · `4. 스마트 알람` 맨 위 3-way 라디오 + 안내 줄 · `BridgePrefs.alarmOutputMode`(키 `alarm_output_mode`) 저장 · 스마트·백업·스누즈·테스트·폴백 모든 경로가 `AlarmRinger.start(soundUri, mode)` 로 같은 방식 사용 · 진동 `USAGE_ALARM`(API 33+ `VibrationAttributes`, API 28~32 `AudioAttributes`) · 진동만이면 소리 재생·페이드인 생략(알림·전체 화면은 유지) · 알람 화면·편집 다이얼로그·테스트 안내 문구 모드별 반영 · `AlarmOutputModeTest` 11개 추가(총 290개) |
| **v8.4** | **13** | **알람별 출력 방식 — `소리` / `진동` / `둘 다`를 알람마다 따로** · `AlarmItem.outputMode`(null=이전 알람→전역 폴백) · 코덱 v2(13필드) + v1(12필드) 호환 · 편집 다이얼로그 3-way 라디오 `rgEditOutputMode` + 안내 줄 + 진동만이면 소리 줄 안내 · 알람 카드 배지 `tvAlarmCardMode`(`출력 소리`/`출력 진동`/`출력 둘 다`) · 메인 전역 라디오는 `새 알람 기본값`으로 변경 · 스마트·백업·스누즈는 그 알람의 `outputMode` 사용(스누즈 보존) · 미리보기·10초 테스트는 가장 가까운 활성 알람의 방식 · 알람 화면·알림 문구·로그(`알람 <라벨> · 출력 …`) 반영 · `AlarmPerAlarmOutputModeTest` 17개 추가(총 307개) · 최종 APK는 영구 로컬 디버그 키스토어로 서명(인증서 SHA-256 `52b1829f…`) |
| **v8.5** | **14** | **실기 로그의 두 프로토콜 실패 수정** — 심박: `0x1E 0x03` 조회의 **`0x9E` 회신**(=`0x1E|0x80`, byte[1]=BPM) 파싱 · `0xEE`(웜업) 0 처리 · `HrQueryPolicy` **1.5초 뒤 첫 조회 → 1초마다**·값이 들어와도 3개까지 계속 · 스마트 심박 **35초 × 1회**(웜업 ~25초) · `69 01 00`(QRing SDK) 6초 무응답 재시도 · `RealtimeFrameTrace` `0x1E/0x9E` 구분 + 회신/기타 원본 hex. 가속도: `AccelResponseTrace`(**첫 2개 `0xA1 0x03` 원본 hex**·고유 수·다른 subtype) · `RingPoller` `0xA1 0x03 원본 응답`/`고정값` 경고 · 30초 줄 `A1 0x03 고유 N개` · 진단 줄 `센서 고정(0xA1 0x03 캐시값)` · RAW 스트림은 자동 시작 안 함. `6. 진단` **`빠른 원시 진단 (가속도 8초 + 심박 35초)`** 버튼(`btnQuickSensorDiag`·`tvQuickDiagResult`). `V85ProtocolFixesTest` 8개 등 10개 추가(총 317개) · v8.4 와 같은 영구 키로 서명(덮어쓰기 가능) |
| **v8.6** | **15** | **실험적 RAW 가속도 스트림 (A1 04 04) 기본 ON + 창 시작 심박 1회 체크박스** — `4. 스마트 알람` 에 `실험적: RAW 스트림 (실시간 움직임) 사용` 토글(기본 **ON**)·멈춤 경고 줄·체크박스 `심박수도 같이 보기 (창 시작에 1회 측정)`(기본 **ON**). 순서: 창 시작에 `0x69` 심박 1회(35초) → `0x6A` 정지 → **800ms 대기** → `A1 04 04` → 창 끝까지 연속 스트림 (`A1 0x03` 을 3축 σ `M` 으로 결선 · 30초마다 `RAW 스트림: 샘플 N개 · σ3축 … · 고유 …`). RAW 중 `0x69` 절대 금지(정책 + `ColmiBleClient.rawStreamActive` 하드 가드). 폴백: 시작 실패·첫 샘플 6초 없음·30초 무음·연결 끊김 → 남은 창은 단발 `0xA1 0x03` 폴링(알람 계속). 정지: `A1 02`(R10 웨지) 대신 **재부팅 `08 01`** best-effort(500ms+2초 한도) · **기상 완료 자동 동기화를 먼저** 시도한 뒤 정지 · 연결 실패 시 충전 안내(로그·`tvRawWedgeNotice`·알람 화면) · `기상 창에서만` OFF 모드의 창 전 구간은 RAW 미사용. `6. 진단` **`RAW 스트림 10초 테스트`** (`btnRawStreamTest`·`tvRawStreamTestResult`: 샘플 수·σ3축·고유·평균 + `A1 01/02/03/05` 각각 첫 hex + 재부팅 정지). **`0x16` 심박 로그 설정**: `0x15` 가 0xFF일 때 `16 01` 조회 → 꺼짐이면 extra echo read-modify-write 로 켜기(`16 02 01 <간격> <extra>`) → 재조회 확인. `RawStreamPolicy.kt` · `V86RawStreamTest` 18개 추가(총 335개) · v8.5 와 같은 영구 키로 서명(덮어쓰기 가능) |
| **v8.7** | **16** | **메인 화면 2탭 분리(홈 · 진단) + RAW 스트림 기본 OFF** — 맨 위 `TabLayout` 으로 **`알람`(홈 · 기본 탭)** 과 **`진단 · 테스트`** 를 나눔: `알람` 탭 = 권한 · R10 연결 · 배터리/헬스 · Health Connect · 링 이력 동기화 · 스마트 알람 목록/편집(알람별 출력 방식 유지) · `기상 창에서만 R10 연결` · `심박수도 같이 보기` · `정확한 알람 · 전체 화면 권한 확인` · 현재 상태(+ 링 멈춤 경고); `진단 · 테스트` 탭 = `5. 알람 화면 · 소리 테스트` · `6. 진단`(60초 폴링 · 빠른 원시 진단 · RAW 스트림 10초 테스트) · `7. 실험적 기능 — RAW 스트림` 토글 · 최근 기상 검증 · `로그 보기`. 탭 전환은 두 컨테이너 visibility만 바꿔 진행 중인 감시·테스트·결과를 유지(`MainTab.kt` · `MainTabPolicy` · `onSaveInstanceState` `main_selected_tab`). **`DEFAULT_RAW_STREAM_ENABLED = false`** — 2026-12-28 23:37 실기에서 `RAW 스트림 10초 테스트` 뒤 R10이 `GATT 상태 147`로 멈춘 것 확인 → 기본 OFF(키 `raw_stream_enabled`·저장값은 그대로, 마이그레이션 없음). OFF = `0xA1 0x03` 단발 폴링 + `0x69` 심박(창 안 2분 주기). `V87MainTabTest` 8개 추가(총 343개) · v8.6 과 같은 영구 키로 서명(덮어쓰기 가능) |
| **v8.8** | **17** | **슬라이딩 창 지속 판정 + 기상 창 길이 5~60분 선택** — ① 2026-12-29 06:23:30(0.55) → 06:24:00(0.05) → 06:24:30(0.55) 실기 로그에서 한 구간 잠잠하면 연속 카운트를 0으로 지우던 `(1/2)` 규칙을 **최근 4구간(30초 × 4 ≈ 2분) 슬라이딩 창**으로 교체: 최근 2분 안에 필요 횟수(보통 2회 · 심박 없음 3회 · 낮음 3/4회 · 높음 2/2회 · 심박 억제 4회) 이상 초과하면 발동, 고립된 1회는 여전히 보류. 로그 `보류: 점수 초과·지속 부족 (최근 2분 1/2회)` → `→ 기상 트리거 (최근 2분 2/2회 — 기상 발동)`. `EpochDecision` 에 `recentHits`·`recentEvaluations` 추가 · `PERSISTENCE_WINDOW_EPOCHS = 4` · 데이터 없는 구간은 초과 아님으로 기록. ② 편집 다이얼로그의 기상 창 길이를 라디오 4개(15/25/30/45)에서 **`Spinner` 5~60분 5분 간격 12개**로 바꾸고(기존 값 포함 · `sanitizeWindowMinutes` 5~60 밖은 기본 25 · 저장 코덱/키 변화 없음), 고른 창의 시간 범위·평가 구간 수 안내 줄(`AlarmItem.windowNoteText`). `V88PersistenceAndWindowTest` 11개 추가(총 354개) · v8.7 과 같은 영구 키로 서명(덮어쓰기 가능) |
| **v8.9** | **18** | **밤사이 0x16 심박 기록 간격 선택기 — 5분 / 10분 / 30분 / 링 값 유지 · 기본 5분** · `알람` 탭 3-1 링 저장 이력 동기화에 `밤사이 심박 기록 간격 (0x16)` Spinner(`spHrLogInterval`) + 안내 줄(`기본 5분 · 5분 = 하루 288개 · 10분 = 144개 · 30분 = 48개 / 다음 링 연결·동기화 때 반영`) · `BridgePrefs.hrLogIntervalChoice`(키 `hr_log_interval_choice`, 없거나 허용값 밖→5분) · 수동·자동 이력 동기화가 `0x15` 조회 전에 `0x16` read-modify-write(꺼짐·불일치→쓰기, 켜짐+같음→생략, `링 값 유지`+켜짐→생략, 꺼짐→v8.6처럼 켜기만) → 재조회 `0x16 심박 간격: 30분 → 5분 반영 확인` · 실패해도 나머지 이력 동기화 계속 · `HrLogIntervalPolicy` + `V89HrLogIntervalSelectorTest` 13개(총 367개) · versionCode 18 / 8.9 · 영구 키 `52b1829f…` |

| **v9.0** | **19** | **2탭 정리 · 공유판** — 메인 화면을 `알람`(기본: 다음 알람 한 줄 `tvNextAlarm` · 필요할 때만 보이는 1줄 경고 배너 `tvAlarmTabWarning`(눌러서 `설정 · 권한` 이동) · `+ 알람 추가` · 알람 카드 목록 · 기본 출력 방식)과 `설정 · 권한`(권한·배터리 · R10 · 헬스/Health Connect · 3-1 이력 동기화+0x16 간격 · 4 알람 연결 동작(`기상 창에서만 R10 연결` · `심박수도 같이 보기`) · 5 현재 상태) 2탭으로 정리 · `진단 · 테스트`는 `설정 · 권한` 맨 아래 **접힌 섹션(기본 접힘, `DiagnosticsSectionPolicy`)** — 알람 화면/소리 테스트 · 폴링/원시 진단 · RAW 스트림 10초 테스트 · 실험적 RAW 스트림(기본 OFF) · 최근 기상 검증 · `로그 보기` · 옛 이름 `DIAGNOSTICS` → `SETTINGS` 복원 · 탭 전환은 컨테이너 visibility만(코루틴·결과 유지) · `AlarmTabWarningPolicy` · `V90TabRefactorTest` 16개 추가(총 383개) · 실제 R10 MAC 주소 제거 · 공개 저장소 `colmi-r10-smart-alarm` 신설 |
