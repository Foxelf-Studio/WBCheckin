package foxelf.workbuddy.checkin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.wear.compose.material3.AppScaffold
import foxelf.workbuddy.checkin.ui.AppNavigation
import foxelf.workbuddy.checkin.ui.MainViewModel
import foxelf.workbuddy.checkin.ui.theme.WbTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WbTheme {
                AppScaffold {
                    AppNavigation(viewModel<MainViewModel>())
                }
            }
        }
    }
}
