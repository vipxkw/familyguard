package com.family.guard

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import com.family.guard.child.engine.GuardRuntime
import com.family.guard.child.service.GuardService
import com.family.guard.child.service.SecretCodeReceiver
import com.family.guard.child.ui.ChildApp
import com.family.guard.ui.theme.FamilyGuardTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /** 拦截页点「答题」进来时要直接打开题目，而不是再显示一遍拦截页。 */
    private val openQuizOnLaunch = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        runCatching { GuardService.start(this) }
        // 从拨号暗码进来时强制重新上锁：暗码只是入口，认证仍然靠密码
        handleSecretCode(intent)
        openQuizOnLaunch.value = intent.getBooleanExtra(EXTRA_QUIZ, false)
        watchLock()
        setContent {
            FamilyGuardTheme {
                ChildApp(launchedFromLock = intent.getBooleanExtra("extra_lock", false), openQuiz = openQuizOnLaunch.value)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSecretCode(intent)
        openQuizOnLaunch.value = intent.getBooleanExtra(EXTRA_QUIZ, false)
    }

    private fun handleSecretCode(intent: Intent?) {
        if (intent?.getBooleanExtra(SecretCodeReceiver.EXTRA_FROM_SECRET_CODE, false) == true) {
            GuardRuntime.setParentUnlocked(false)
        }
    }

    // 拦截页就是这个 Activity 里的一个 composable，所以它的可见性等于 Activity 的可见性。
    // 孩子把任务从最近任务里划掉时这里会变成 false，常驻服务据此把拦截页重新拉起来；
    // 只记 lockState 是不够的——界面没了，底下被拦的应用就又露出来了。
    override fun onResume() {
        super.onResume()
        GuardRuntime.setLockVisible(true)
    }

    override fun onPause() {
        GuardRuntime.setLockVisible(false)
        super.onPause()
    }

    override fun onStop() {
        // 退到后台就重新上锁：下次进来还要输家长密码
        GuardRuntime.setParentUnlocked(false)
        GuardRuntime.setLockVisible(false)
        super.onStop()
    }

    /**
     * 锁一解除就关掉自己，让刚才被拦的那个应用回到前台。
     *
     * 否则答题/输密码通过后画面上还是「家庭守护」，孩子得自己去最近任务里切回去，
     * 看起来像被踢出了原来的应用。
     */
    private fun watchLock() {
        lifecycleScope.launch {
            var hadLock = GuardRuntime.lockState.value != null
            GuardRuntime.lockState.collect { state ->
                if (state != null) {
                    hadLock = true
                } else if (hadLock) {
                    hadLock = false
                    if (!isFinishing) finish()
                }
            }
        }
    }

    companion object {
        const val EXTRA_QUIZ = "extra_quiz"
    }
}
