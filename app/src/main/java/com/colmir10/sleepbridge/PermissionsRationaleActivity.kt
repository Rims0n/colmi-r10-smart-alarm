package com.colmir10.sleepbridge

import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * Health Connect 권한 안내 화면 (privacy rationale).
 *
 * Health Connect는 앱이 요청한 권한의 이유를 보여 주기 위해 이 Activity를 띄운다:
 *  - Android 13 이하: action `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE`
 *  - Android 14 이상: activity-alias `ViewPermissionUsageActivity`
 *    (action `android.view.action.VIEW_PERMISSION_USAGE` + category `HEALTH_PERMISSIONS`)
 * 둘 다 AndroidManifest.xml 에 등록되어 있다.
 */
class PermissionsRationaleActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val body = """
            콜미 R10 스마트 알람 — Health Connect 권한 사용 안내

            이 앱은 콜미 R10 스마트링(블루투스)에서 직접 읽은 아래 건강 기록을 사용자의 폰 안에 있는
            Health Connect에 쓰기만 합니다. 읽기는 하지 않으며, 외부 서버로 보내지 않습니다.

            · 심박수 (android.permission.health.WRITE_HEART_RATE)
              — 스마트 알람 감시 중과 '지금 읽기'를 눌렀을 때 0x69 실시간 심박 측정값
            · 혈중산소포화도 SpO2 (android.permission.health.WRITE_OXYGEN_SATURATION)
              — 같은 시점의 0x69 실시간 SpO2 측정값
            · 걸음 수 (android.permission.health.WRITE_STEPS)
              — 링에 저장된 오늘의 15분 구간별 걸음 수
            · 수면(단계) · HRV · 체온 — 기상 완료 후 링 저장 이력 동기화(0x27 · 0x39 · 0x25)

            기록한 데이터는 삼성 헬스 등 Health Connect에 연결된 앱에서 볼 수 있습니다.
            앱의 'Health Connect 기록' 스위치를 끄거나, Health Connect 설정에서
            언제든 권한을 회수할 수 있으며, 그 뒤로는 아무 기록도 쓰지 않습니다.
        """.trimIndent()

        val tv = TextView(this).apply {
            this.text = body
            textSize = 15f
            setLineSpacing(0f, 1.2f)
            setPadding(56, 72, 56, 56)
        }
        setContentView(ScrollView(this).apply { addView(tv) })
    }
}
