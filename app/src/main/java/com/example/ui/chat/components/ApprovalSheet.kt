package com.example.ui.chat.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.Risk
import com.example.domain.policy.ApprovalRequest
import com.example.ui.theme.AriaThemeTokens
import com.example.ui.theme.JetBrainsMonoFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApprovalSheet(
    request: ApprovalRequest?,
    onApprove: () -> Unit,
    onApproveAlways: () -> Unit,
    onReject: () -> Unit
) {
    if (request == null) return

    val ariaColors = AriaThemeTokens.colors
    val accent = when (request.spec.risk) {
        Risk.READ_ONLY -> ariaColors.riskReadOnly
        Risk.MUTATING -> ariaColors.riskMutating
        Risk.DESTRUCTIVE -> ariaColors.riskDestructive
    }
    val riskLabel = stringResource(
        when (request.spec.risk) {
            Risk.READ_ONLY -> R.string.risk_read_only
            Risk.MUTATING -> R.string.risk_mutating
            Risk.DESTRUCTIVE -> R.string.risk_destructive
        }
    )

    ModalBottomSheet(
        onDismissRequest = onReject,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = if (request.spec.risk == Risk.DESTRUCTIVE) {
                        Icons.Default.Warning
                    } else {
                        Icons.Default.Security
                    },
                    contentDescription = riskLabel,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = request.spec.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = accent,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    color = accent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = riskLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = request.toolName,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = JetBrainsMonoFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(12.dp))
            Surface(
                color = ariaColors.terminalBg,
                border = BorderStroke(1.dp, ariaColors.terminalBorder),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = request.spec.detail,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp, max = 200.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            request.spec.preview?.takeIf { it.isNotBlank() }?.let { preview ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.approval_preview_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Surface(
                    color = ariaColors.terminalBg,
                    border = BorderStroke(1.dp, ariaColors.terminalBorder),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = preview,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 36.dp, max = 140.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp),
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onApprove,
                    colors = if (request.spec.risk == Risk.DESTRUCTIVE) {
                        ButtonDefaults.buttonColors(
                            containerColor = ariaColors.riskDestructive,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("approve_button")
                ) {
                    Text(stringResource(R.string.action_approve))
                }
                OutlinedButton(
                    onClick = onReject,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("reject_button")
                ) {
                    Text(stringResource(R.string.action_reject))
                }
            }

            if (request.spec.risk != Risk.DESTRUCTIVE) {
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = onApproveAlways,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("approve_always_button")
                ) {
                    Text(stringResource(R.string.action_approve_always))
                }
            }
        }
    }
}
