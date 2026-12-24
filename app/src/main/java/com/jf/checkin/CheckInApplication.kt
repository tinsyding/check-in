package com.jf.checkin

import android.app.Application
import com.jf.checkin.data.remote.AiwenClassroomClient
import com.jf.checkin.data.remote.GraderApiClient
import com.jf.checkin.data.repository.AiwenCredentialVault
import com.jf.checkin.data.repository.GraderCredentialVault
import com.jf.checkin.data.repository.HistoryRepository
import com.jf.checkin.data.repository.StudentRepository
import com.jf.checkin.data.repository.UserPrefRepository
import com.jf.checkin.logic.TmsReminderScheduler
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class CheckInApplication : Application() {

    lateinit var prefRepository: UserPrefRepository
        private set

    lateinit var studentRepository: StudentRepository
        private set

    lateinit var historyRepository: HistoryRepository
        private set

    lateinit var aiwenCredentialVault: AiwenCredentialVault
        private set

    lateinit var graderCredentialVault: GraderCredentialVault
        private set

    lateinit var graderApiClient: GraderApiClient
        private set

    val aiwenClassroomClient: AiwenClassroomClient = AiwenClassroomClient()

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        prefRepository = UserPrefRepository(this)
        studentRepository = StudentRepository(prefRepository)
        historyRepository = HistoryRepository(this)
        aiwenCredentialVault = AiwenCredentialVault(this)
        graderCredentialVault = GraderCredentialVault(this)
        graderApiClient = GraderApiClient(graderCredentialVault)

        // 每天 18:00 的未同步班级提醒，使用 WorkManager 在本地调度，不需要远程推送服务。
        if (prefRepository.tmsDailyReminderEnabled) {
            TmsReminderScheduler.schedule(this)
        } else {
            TmsReminderScheduler.cancel(this)
        }
    }
}
