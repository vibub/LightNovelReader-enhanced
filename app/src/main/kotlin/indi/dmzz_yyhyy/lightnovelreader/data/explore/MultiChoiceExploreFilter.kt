package indi.dmzz_yyhyy.lightnovelreader.data.explore

internal fun normalizeMultiChoiceSelection(
    selection: Set<String>,
    choices: List<String>,
    defaultChoice: String,
    maxSelections: Int
): Set<String> {
    if (defaultChoice in selection) return setOf(defaultChoice)
    return choices
        .filter(selection::contains)
        .take(maxSelections)
        .toCollection(linkedSetOf())
        .ifEmpty { linkedSetOf(defaultChoice) }
}
