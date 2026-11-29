package com.jf.checkin.ui.pdf

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.jf.checkin.ui.theme.JFCheckInTheme

/**
 * 独立的 PDF 无损反色工具页：
 * - 作为系统分享（ACTION_SEND）和打开方式（ACTION_VIEW）目标接收 PDF
 * - 也可以从主界面顶部栏直接进入
 */
class PdfInverterActivity : ComponentActivity() {

    private val viewModel: PdfInverterViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (savedInstanceState == null) {
            viewModel.handleIncomingIntent(intent)
        }

        setContent {
            JFCheckInTheme {
                val state by viewModel.state.collectAsState()

                PdfInverterScreen(
                    state = state,
                    onPickFiles = viewModel::openFiles,
                    onLoadThumbnail = viewModel::loadThumbnail,
                    onTogglePage = viewModel::togglePageSelection,
                    onSmartSelect = viewModel::smartSelect,
                    onSelectAll = viewModel::selectAll,
                    onSelectNone = viewModel::selectNone,
                    onInvertSelection = viewModel::invertSelection,
                    onSelectOdd = viewModel::selectOddPages,
                    onSelectEven = viewModel::selectEvenPages,
                    onRangeInputChange = viewModel::setRangeInput,
                    onApplyRange = viewModel::applyPageRange,
                    onToggleReorderMode = viewModel::setReorderMode,
                    onMovePage = viewModel::movePage,
                    onResetOrder = viewModel::resetPageOrder,
                    onManualWhitenChange = viewModel::setManualWhiten,
                    onAutoDetectBg = viewModel::autoDetectBackground,
                    onResetWhiten = viewModel::resetWhiten,
                    onCompatModeChange = viewModel::setCompatMode,
                    onCompatQualityChange = viewModel::setCompatQuality,
                    onExport = viewModel::exportPdf,
                    onShowMessage = viewModel::showMessage,
                    onMessageShown = viewModel::dismissMessage,
                    onBack = { finish() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleIncomingIntent(intent)
    }
}
