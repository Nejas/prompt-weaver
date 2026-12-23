package org.example.project.ui.components.icons

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import org.example.project.ui.generated.resources.Res
import org.example.project.ui.generated.resources.ic_add
import org.example.project.ui.generated.resources.ic_arrow_forward
import org.example.project.ui.generated.resources.ic_arrow_left
import org.example.project.ui.generated.resources.ic_arrow_upward
import org.example.project.ui.generated.resources.ic_close
import org.example.project.ui.generated.resources.ic_check
import org.example.project.ui.generated.resources.ic_content_copy
import org.example.project.ui.generated.resources.ic_person
import org.example.project.ui.generated.resources.ic_refresh
import org.example.project.ui.generated.resources.ic_settings
import org.example.project.ui.theme.CompliTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

/** Shared Material Symbols Outlined icons for both platforms. */
enum class CompliIconType(internal val resource: DrawableResource) {
    Back(Res.drawable.ic_arrow_left),
    Settings(Res.drawable.ic_settings),
    Profile(Res.drawable.ic_person),
    Refresh(Res.drawable.ic_refresh),
    Add(Res.drawable.ic_add),
    Close(Res.drawable.ic_close),
    Forward(Res.drawable.ic_arrow_forward),
    Send(Res.drawable.ic_arrow_upward),
    Copy(Res.drawable.ic_content_copy),
    Check(Res.drawable.ic_check),
}

/** Pass null when the enclosing control already describes the action. */
@Composable
fun CompliIcon(
    icon: CompliIconType,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Icon(
        painter = painterResource(icon.resource),
        contentDescription = contentDescription,
        modifier = modifier.size(CompliTheme.iconSizes.medium),
        tint = tint,
    )
}
