package com.bilimusic.ui.screens.firstlaunch

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bilimusic.ui.components.GlassCard

@Composable
fun DisclaimerPage(
    accepted: Boolean,
    cooldownRemaining: Int,
    onAcceptChanged: (Boolean) -> Unit,
    onNext: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Spacer(modifier = Modifier.height(48.dp))

        // App icon placeholder with animation（Expressive 个性形状英雄容器）
        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(MaterialShapes.Cookie9Sided.toShape())
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "B",
                style = MaterialTheme.typography.displayMedium,
                color = MaterialTheme.colorScheme.onPrimary,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Bilimusic",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )

        Text(
            text = "新一代音乐播放器",
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.7f)
        )

        Spacer(modifier = Modifier.height(32.dp))

        GlassCard {
            Text(
                text = "免责声明",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = disclaimerText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 22.sp
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Checkbox for acceptance
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Checkbox(
                    checked = accepted,
                    onCheckedChange = onAcceptChanged,
                    colors = CheckboxDefaults.colors(
                        checkedColor = MaterialTheme.colorScheme.primary
                    )
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "我已阅读并同意以上条款",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Next button with cooldown
        Button(
            onClick = onNext,
            enabled = accepted && cooldownRemaining == 0,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = MaterialTheme.shapes.large,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
            )
        ) {
            if (accepted && cooldownRemaining > 0) {
                Text(
                    text = "请等待 ${cooldownRemaining} 秒",
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(modifier = Modifier.width(8.dp))
                LinearWavyProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    trackColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.3f),
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.6f)
                )
            } else {
                Text(
                    text = "下一步",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }

        Spacer(modifier = Modifier.height(48.dp))
    }
}

private val disclaimerText = """
Bilimusic 是一款开源的第三方音乐播放器，仅供学习与交流使用。

1. 版权声明
本应用不提供任何音乐内容的存储或托管服务。所有音乐内容均来自用户自行导入或第三方平台（如哔哩哔哩、网易云音乐等）的公开接口。音乐版权归原作者及版权方所有。

2. 用户责任
用户应遵守相关法律法规，不得将本应用用于任何侵犯他人知识产权的行为。用户使用本应用所产生的任何法律风险，由用户自行承担。

3. 第三方服务
本应用与哔哩哔哩、网易云音乐等平台无任何关联关系。使用第三方服务时，请遵守相应平台的服务条款。

4. 免责
本应用开发者不承担因使用本应用而产生的任何直接或间接损失或责任，包括但不限于版权纠纷、数据丢失等。

5. 开源许可
本应用基于开源协议发布，源代码可在 GitHub 获取。欢迎贡献代码与提出建议。

如不同意以上条款，请退出本应用。
""".trimIndent()
