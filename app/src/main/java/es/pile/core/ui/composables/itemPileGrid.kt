package es.pile.core.ui.composables

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import es.pile.PileModel
import es.pile.R
import java.time.LocalDateTime


fun LazyListScope.itemPileGrid(
    piles: List<PileModel>,
    availableWidth: Dp,
    coloredPileIds: List<String>,
    onPileClick: (id: String) -> Unit = {},
    onNewPileClick: (() -> Unit)? = null,
    backgroundColor: Color = Color.Transparent,
    itemModifier: Modifier = Modifier
) {
    val addPile = PileModel(
        id = "0",
        name = "",
        iconId = "",
        colorNumber = null,
        modificationDateTime = LocalDateTime.now()
    )

    val pilesAddPile = if (onNewPileClick == null) piles else piles + addPile

    adaptiveSizeItemsGrid(
        backgroundColor = backgroundColor,
        availableWidth = availableWidth,
        itemList = pilesAddPile,
        minimumItemWidth = 190.dp,
        horizontalSpacing = 8.dp,
        verticalSpacing = 8.dp,
        horizontalPadding = 16.dp,
        content = { modifier, pileModel ->
            if (pileModel != addPile) {
                Pile(
                    pileModel = pileModel,
                    modifier = modifier.fillMaxHeight().then(itemModifier),
                    onClick = onPileClick,
                    isColored = coloredPileIds.contains(pileModel.id)
                )
            } else {
                Pile(
                    pileModel = PileModel(
                        id = "0",
                        name = stringResource(R.string.new_pile),
                        iconId = "Add",
                        colorNumber = null,
                        modificationDateTime = LocalDateTime.now()
                    ),
                    modifier = modifier.fillMaxHeight().then(itemModifier),
                    onClick = { onNewPileClick?.invoke() },
                    isColored = false
                )
            }
        }
    )
}