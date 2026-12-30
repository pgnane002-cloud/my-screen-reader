package com.example.service

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import com.example.data.model.EarconType
import com.example.data.model.FocusDetailLevel
import com.example.data.model.FocusSettings
import com.example.data.model.NavigationMode
import com.example.data.model.ScreenStopSummary
import com.example.data.model.VerbositySettings
import kotlin.math.abs

/**
 * Single unified focus tree shared by BOTH Explore-by-Touch and Swipe navigation.
 * Ensures small clickable controls (like Collapse, View code, Copy code) are never skipped
 * or merged into parent wrappers, and orders all stops top-to-bottom, left-to-right by row.
 */
object FocusNodeTree {

    data class FocusStop(
        val index: Int,
        val node: AccessibilityNodeInfo,
        val bounds: Rect,
        val label: String,
        val spokenText: String,
        val roleName: String,
        val earconType: EarconType,
        val sliderFraction: Float? = null,
        val headingLevel: Int = 0, // 0 = not heading, 1..3 = level
        val isButton: Boolean = false,
        val isLink: Boolean = false,
        val isControl: Boolean = false,
        val isEditable: Boolean = false,
        val isImage: Boolean = false,
        val isList: Boolean = false,
        val isLandmark: Boolean = false,
        val category: String = "Items",
        val positionText: String = "",
        val groupedCount: Int = 1
    ) {
        fun toSummary(): ScreenStopSummary = ScreenStopSummary(
            index = index,
            label = label,
            roleName = roleName,
            earconType = earconType,
            positionText = positionText,
            category = category,
            left = bounds.left,
            top = bounds.top,
            right = bounds.right,
            bottom = bounds.bottom
        )
    }

    fun buildStops(
        root: AccessibilityNodeInfo?,
        settings: FocusSettings,
        verbosity: VerbositySettings = VerbositySettings()
    ): List<FocusStop> {
        if (root == null) return emptyList()
        val detailLevel = FocusDetailLevel.fromId(settings.detailLevelId)
        val rawCandidates = mutableListOf<RawCandidate>()
        val rootRect = Rect().also { runCatching { root.getBoundsInScreen(it) } }
        val screenBounds = if (!rootRect.isEmpty && rootRect.width() > 0 && rootRect.height() > 0) {
            LabelTransformer.BoundsBox(rootRect.left, rootRect.top, rootRect.right, rootRect.bottom)
        } else {
            null
        }
        val allNonClickableTexts = mutableListOf<LabelTransformer.PositionedText>()
        collectNonClickableTextNodes(root, depth = 0, out = allNonClickableTexts)
        val consumedTextBounds = mutableSetOf<Rect>()
        collectCandidates(
            node = root,
            settings = settings,
            detailLevel = detailLevel,
            verbosity = verbosity,
            screenBounds = screenBounds,
            nonClickableTexts = allNonClickableTexts,
            consumedTextBounds = consumedTextBounds,
            depth = 0,
            out = rawCandidates
        )

        // Sort visually: top-to-bottom, left-to-right respecting horizontal rows
        val sorted = sortVisually(rawCandidates)

        // Optionally deduplicate identical adjacent non-control text stops
        val deduped = if (detailLevel == FocusDetailLevel.DETAILED) {
            sorted
        } else {
            removeDuplicateOverlaps(sorted)
        }

        // Optional grouping of similar consecutive non-interactive list items
        val maybeGrouped = if (settings.groupSimilarItems) {
            groupSimilarStops(deduped)
        } else {
            deduped.map { it to 1 }
        }

        // Compute counts per role for "Button 4 of 12" style position announcements
        val roleTotals = mutableMapOf<String, Int>()
        maybeGrouped.forEach { (cand, _) ->
            val key = cand.roleName.ifBlank { "Item" }
            roleTotals[key] = (roleTotals[key] ?: 0) + 1
        }
        val roleSeen = mutableMapOf<String, Int>()

        var nextStopIndex = 0
        return maybeGrouped.mapIndexedNotNull { idx, (cand, groupCount) ->
            val roleKey = cand.roleName.ifBlank { "Item" }
            val currentPos = (roleSeen[roleKey] ?: 0) + 1
            roleSeen[roleKey] = currentPos
            val totalForRole = roleTotals[roleKey] ?: 1
            val positionText = if (totalForRole > 1 && cand.isActionableOrSpecial) {
                "$roleKey $currentPos of $totalForRole"
            } else {
                "$roleKey ${idx + 1} of ${maybeGrouped.size}"
            }

            val baseLabel = if (groupCount > 1) {
                "${cand.label} ($groupCount items)"
            } else {
                cand.label
            }
            val spoken = buildSpokenText(cand, baseLabel, positionText, detailLevel, verbosity)
            if (cand.isUnlabeledIcon && !verbosity.speakUnlabeledIcons && spoken.isBlank()) {
                return@mapIndexedNotNull null
            }

            FocusStop(
                index = nextStopIndex++,
                node = cand.node,
                bounds = cand.bounds,
                label = baseLabel,
                spokenText = spoken,
                roleName = roleKey,
                earconType = cand.earconType,
                sliderFraction = cand.sliderFraction,
                headingLevel = cand.headingLevel,
                isButton = cand.isButton,
                isLink = cand.isLink,
                isControl = cand.isControl,
                isEditable = cand.isEditable,
                isImage = cand.isImage,
                isList = cand.isList,
                isLandmark = cand.isLandmark,
                category = cand.category,
                positionText = positionText,
                groupedCount = groupCount
            )
        }
    }

    fun filterByMode(stops: List<FocusStop>, mode: NavigationMode): List<FocusStop> {
        return when (mode) {
            NavigationMode.DEFAULT,
            NavigationMode.CHARACTERS,
            NavigationMode.WORDS,
            NavigationMode.LINES,
            NavigationMode.PARAGRAPHS -> stops
            NavigationMode.HEADINGS -> stops.filter { it.headingLevel > 0 }
            NavigationMode.HEADING_1 -> stops.filter { it.headingLevel == 1 }
            NavigationMode.HEADING_2 -> stops.filter { it.headingLevel == 2 }
            NavigationMode.HEADING_3 -> stops.filter { it.headingLevel == 3 }
            NavigationMode.BUTTONS -> stops.filter { it.isButton }
            NavigationMode.LINKS -> stops.filter { it.isLink }
            NavigationMode.CONTROLS -> stops.filter { it.isControl }
            NavigationMode.EDIT_BOXES -> stops.filter { it.isEditable }
            NavigationMode.IMAGES -> stops.filter { it.isImage }
            NavigationMode.LISTS -> stops.filter { it.isList }
            NavigationMode.LANDMARKS -> stops.filter { it.isLandmark }
        }
    }

    fun buildScreenOverviewSummary(stops: List<FocusStop>): String {
        if (stops.isEmpty()) return "This screen has no readable items."
        val buttons = stops.count { it.isButton }
        val headings = stops.filter { it.headingLevel > 0 }
        val links = stops.count { it.isLink }
        val edits = stops.count { it.isEditable }
        val controls = stops.count { it.isControl }
        val images = stops.count { it.isImage }

        val parts = mutableListOf<String>()
        if (buttons > 0) parts.add("$buttons ${if (buttons == 1) "button" else "buttons"}")
        if (headings.isNotEmpty()) parts.add("${headings.size} ${if (headings.size == 1) "heading" else "headings"}")
        if (links > 0) parts.add("$links ${if (links == 1) "link" else "links"}")
        if (edits > 0) parts.add("$edits ${if (edits == 1) "edit box" else "edit boxes"}")
        if (controls > 0) parts.add("$controls ${if (controls == 1) "control" else "controls"}")
        if (images > 0) parts.add("$images ${if (images == 1) "image" else "images"}")
        if (parts.isEmpty()) parts.add("${stops.size} readable items")

        val sb = StringBuilder("Screen overview: ")
        sb.append(parts.joinToString(", ")).append(".")
        if (headings.isNotEmpty()) {
            val names = headings.take(6).joinToString(", ") { it.label }
            sb.append(" Headings are: ").append(names).append(".")
        }
        return sb.toString()
    }

    fun findStopIndexForTouch(
        stops: List<FocusStop>,
        bounds: Rect,
        text: String
    ): Int {
        if (stops.isEmpty()) return -1
        if (!bounds.isEmpty) {
            val exact = stops.indexOfFirst { it.bounds == bounds }
            if (exact >= 0) return exact
            // Smallest containing stop (so touching a small button inside a card picks the button)
            val cx = bounds.centerX()
            val cy = bounds.centerY()
            val containing = stops
                .filter { it.bounds.contains(cx, cy) }
                .minByOrNull { it.bounds.width().toLong() * it.bounds.height().toLong() }
            if (containing != null) return containing.index
        }
        val clean = text.trim()
        if (clean.isNotEmpty()) {
            val byLabel = stops.indexOfFirst {
                it.label.equals(clean, ignoreCase = true) ||
                    clean.startsWith(it.label, ignoreCase = true)
            }
            if (byLabel >= 0) return byLabel
        }
        return -1
    }

    private data class RawCandidate(
        val node: AccessibilityNodeInfo,
        val bounds: Rect,
        val label: String,
        val stateSuffix: String,
        val roleName: String,
        val earconType: EarconType,
        val sliderFraction: Float?,
        val headingLevel: Int,
        val isButton: Boolean,
        val isLink: Boolean,
        val isControl: Boolean,
        val isEditable: Boolean,
        val isImage: Boolean,
        val isList: Boolean,
        val isLandmark: Boolean,
        val isDisabled: Boolean,
        val isClickable: Boolean,
        val category: String,
        val hintText: String = "",
        val detailedDescription: String = "",
        val isToggleable: Boolean = false,
        val isUnlabeledIcon: Boolean = false
    ) {
        val isActionableOrSpecial: Boolean
            get() = isButton || isLink || isControl || isEditable || isImage || headingLevel > 0 || isClickable
    }

    private fun collectNonClickableTextNodes(
        node: AccessibilityNodeInfo?,
        depth: Int,
        out: MutableList<LabelTransformer.PositionedText>
    ) {
        if (node == null || depth > 45 || !node.isVisibleToUser) return
        val isInteractive = node.isClickable || node.isLongClickable || node.isCheckable || node.isEditable
        if (!isInteractive) {
            val text = extractDirectLabel(node)
            if (text.isNotBlank() && !isPureNoiseText(text)) {
                val rect = Rect()
                runCatching { node.getBoundsInScreen(rect) }
                val box = LabelTransformer.BoundsBox(rect.left, rect.top, rect.right, rect.bottom)
                if (box.isValid) {
                    out.add(LabelTransformer.PositionedText(text = text, bounds = box))
                }
            }
        }
        for (i in 0 until node.childCount) {
            collectNonClickableTextNodes(node.getChild(i), depth + 1, out)
        }
    }

    private fun collectCandidates(
        node: AccessibilityNodeInfo?,
        settings: FocusSettings,
        detailLevel: FocusDetailLevel,
        verbosity: VerbositySettings,
        screenBounds: LabelTransformer.BoundsBox?,
        nonClickableTexts: List<LabelTransformer.PositionedText>,
        consumedTextBounds: MutableSet<Rect>,
        depth: Int,
        out: MutableList<RawCandidate>
    ) {
        if (node == null || depth > 45 || !node.isVisibleToUser) return
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val hasBounds = !bounds.isEmpty && bounds.width() > 0 && bounds.height() > 0

        val isScrollContainer = node.isScrollable
        val isClickable = node.isClickable || node.isLongClickable
        val isCheckable = node.isCheckable
        val isEditable = node.isEditable
        val isFocusable = node.isFocusable
        val isInteractive = isClickable || isCheckable || isEditable

        // If this non-clickable text node was already absorbed as the label of a clickable icon above it, skip it.
        if (!isInteractive && hasBounds && consumedTextBounds.contains(bounds)) {
            return
        }

        // Only split a clickable parent wrapper if it genuinely contains multiple separate clickable actions
        // (e.g., a card with Collapse + View code + Copy code) OR a much smaller standalone control alongside other content.
        // Single-icon share-sheet tiles remain ONE unified stop!
        val hasSeparateActions = isClickable && hasMultipleSeparateClickableActions(node, bounds)

        val directLabel = extractDirectLabel(node)
        val className = node.className?.toString().orEmpty()
        val isImageNode = isImageClass(className)
        val isHeadingNode = detectHeadingLevel(node) > 0

        val skipDecorativeImage = isImageNode && !isInteractive && directLabel.isBlank() && !settings.readDecorativeImages

        if (hasSeparateActions) {
            for (i in 0 until node.childCount) {
                collectCandidates(
                    node.getChild(i), settings, detailLevel, verbosity,
                    screenBounds, nonClickableTexts, consumedTextBounds, depth + 1, out
                )
            }
            return
        }

        // Scrollable containers are structural unless they themselves carry direct actionable meaning
        val isPlainScrollWrapper = isScrollContainer && !isClickable && !isCheckable && !isEditable && directLabel.isBlank()
        if (isPlainScrollWrapper) {
            if (detailLevel == FocusDetailLevel.DETAILED && hasBounds) {
                out.add(buildCandidate(node, bounds, "Scrollable list", settings, verbosity, screenBounds))
            }
            for (i in 0 until node.childCount) {
                collectCandidates(
                    node.getChild(i), settings, detailLevel, verbosity,
                    screenBounds, nonClickableTexts, consumedTextBounds, depth + 1, out
                )
            }
            return
        }

        val shouldEmitNode = when {
            skipDecorativeImage -> false
            !hasBounds -> false
            // Rule 1: Every clickable, long-clickable, checkable, editable node is ALWAYS a stop — never stay silent!
            isInteractive -> true
            isHeadingNode && directLabel.isNotBlank() -> true
            isImageNode && (directLabel.isNotBlank() || settings.readDecorativeImages) -> true
            detailLevel == FocusDetailLevel.SIMPLE -> {
                val hasLandmark = isLandmarkNode(node)
                hasLandmark || (directLabel.length >= 24 && isFocusable)
            }
            detailLevel == FocusDetailLevel.NORMAL -> {
                directLabel.isNotBlank() && !isPureNoiseText(directLabel)
            }
            else -> {
                directLabel.isNotBlank() || (isFocusable && node.childCount == 0 && settings.readUnlabelledButtons)
            }
        }

        if (shouldEmitNode) {
            val rawLabel = when {
                isInteractive || (isFocusable && node.childCount > 0) -> {
                    val combinedParts = mutableListOf<String>()
                    combinedParts.addAll(extractDirectLabelParts(node))
                    gatherDescendantLabelParts(node, combinedParts)
                    val joined = LabelTransformer.joinUniqueLabelParts(combinedParts)
                    if (joined.isNotBlank()) {
                        joined
                    } else if (isInteractive) {
                        val nodeBox = LabelTransformer.BoundsBox(bounds.left, bounds.top, bounds.right, bounds.bottom)
                        val nearbyMatches = LabelTransformer.findTextsInsideOrBelow(nodeBox, nonClickableTexts)
                        nearbyMatches.forEach { matched ->
                            consumedTextBounds.add(
                                Rect(matched.bounds.left, matched.bounds.top, matched.bounds.right, matched.bounds.bottom)
                            )
                        }
                        LabelTransformer.joinUniqueLabelParts(nearbyMatches.map { it.text })
                    } else {
                        ""
                    }
                }
                directLabel.isNotBlank() -> directLabel
                isImageNode -> "Image"
                else -> "Unlabeled item"
            }
            out.add(buildCandidate(node, bounds, rawLabel, settings, verbosity, screenBounds))
            // Rule 3: When a parent container is emitted as a stop, NEVER emit child icons or child text as separate stops!
            if (isInteractive && !hasSeparateActions) {
                return
            }
        }

        for (i in 0 until node.childCount) {
            collectCandidates(
                node.getChild(i), settings, detailLevel, verbosity,
                screenBounds, nonClickableTexts, consumedTextBounds, depth + 1, out
            )
        }
    }

    private fun hasMultipleSeparateClickableActions(node: AccessibilityNodeInfo, parentBounds: Rect): Boolean {
        val found = mutableListOf<Rect>()
        fun check(current: AccessibilityNodeInfo?, depth: Int) {
            if (current == null || depth > 5 || found.size >= 2) return
            for (i in 0 until current.childCount) {
                val child = current.getChild(i) ?: continue
                if (!child.isVisibleToUser) continue
                val childInteractive = child.isClickable || child.isLongClickable || child.isCheckable || child.isEditable
                if (childInteractive) {
                    val r = Rect()
                    runCatching { child.getBoundsInScreen(r) }
                    if (!r.isEmpty) found.add(r)
                    if (found.size >= 2) return
                } else {
                    check(child, depth + 1)
                }
            }
        }
        check(node, 0)
        if (found.size >= 2) return true
        // Single nested clickable child: keep parent unified unless child is much smaller and distinct from parent
        // (for example, a small Edit/Copy button tucked inside a much larger card container).
        if (found.size == 1 && !parentBounds.isEmpty) {
            val childRect = found.first()
            val parentArea = parentBounds.width().toLong() * parentBounds.height().toLong()
            val childArea = childRect.width().toLong() * childRect.height().toLong()
            val parentHasTextLabel = extractDirectLabel(node).isNotBlank()
            val parentHasMultipleChildren = node.childCount >= 2
            val childIsTinyRelative = parentArea > 0L && childArea * 100L < parentArea * 40L
            return childIsTinyRelative && parentHasMultipleChildren && parentHasTextLabel
        }
        return false
    }

    private fun gatherDescendantLabelParts(node: AccessibilityNodeInfo, out: MutableList<String>) {
        fun gather(current: AccessibilityNodeInfo?, depth: Int) {
            if (current == null || depth > 10 || out.size >= 24) return
            for (i in 0 until current.childCount) {
                val child = current.getChild(i) ?: continue
                if (!child.isVisibleToUser) continue
                out.addAll(extractDirectLabelParts(child))
                gather(child, depth + 1)
            }
        }
        gather(node, 0)
    }

    private fun extractDirectLabelParts(node: AccessibilityNodeInfo): List<String> {
        val parts = mutableListOf<String>()
        runCatching { node.contentDescription?.toString()?.trim() }.getOrNull()
            ?.takeIf { it.isNotEmpty() }?.let(parts::add)
        runCatching { node.text?.toString()?.trim() }.getOrNull()
            ?.takeIf { it.isNotEmpty() }?.let(parts::add)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { node.stateDescription?.toString()?.trim() }.getOrNull()
                ?.takeIf { it.isNotEmpty() }?.let(parts::add)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { node.hintText?.toString()?.trim() }.getOrNull()
                ?.takeIf { it.isNotEmpty() }?.let(parts::add)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { node.tooltipText?.toString()?.trim() }.getOrNull()
                ?.takeIf { it.isNotEmpty() }?.let(parts::add)
        }
        return parts
    }

    private fun extractDirectLabel(node: AccessibilityNodeInfo): String {
        return LabelTransformer.joinUniqueLabelParts(extractDirectLabelParts(node))
    }

    private fun buildCandidate(
        node: AccessibilityNodeInfo,
        bounds: Rect,
        rawLabel: String,
        settings: FocusSettings,
        verbosity: VerbositySettings,
        screenBounds: LabelTransformer.BoundsBox?
    ): RawCandidate {
        val className = node.className?.toString().orEmpty()
        val lowerClass = className.lowercase()
        val roleDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            node.extras?.getCharSequence("AccessibilityNodeInfo.roleDescription")?.toString()?.trim().orEmpty()
        } else ""
        val lowerRole = roleDesc.lowercase()

        val disabled = !node.isEnabled
        val isEditable = node.isEditable || lowerClass.contains("edittext")
        val isSwitch = lowerClass.contains("switch") || lowerRole.contains("switch") || lowerRole.contains("toggle")
        val isRadio = lowerClass.contains("radiobutton") || lowerRole.contains("radio")
        val isCheckbox = lowerClass.contains("checkbox") || lowerRole.contains("checkbox")
        val isTab = lowerRole.contains("tab") || lowerClass.contains("tabview") ||
            (node.isSelected && lowerClass.contains("linearlayout") && node.parent?.className?.toString()?.lowercase()?.contains("tab") == true)
        val rangeInfo = node.rangeInfo
        val isSlider = rangeInfo != null || lowerClass.contains("seekbar") || lowerRole.contains("slider")
        val isLink = lowerRole.contains("link") || lowerClass.contains("urlspan") ||
            rawLabel.startsWith("http://", true) || rawLabel.startsWith("https://", true)
        val headingLevel = detectHeadingLevel(node)
        val isImage = isImageClass(className) || lowerRole.contains("image")
        val isList = node.collectionInfo != null || lowerClass.contains("recyclerview") ||
            lowerClass.contains("listview") || lowerRole.contains("list")
        val isListItem = node.collectionItemInfo != null && !isTab
        val isLandmark = isLandmarkNode(node)
        val isControl = isSwitch || isRadio || isCheckbox || node.isCheckable || isSlider || isTab
        val isButton = !isEditable && !isControl && !isLink && (
            node.isClickable || node.isLongClickable ||
                lowerClass.contains("button") || lowerRole.contains("button")
            )

        // Transform icon symbols, aliases, resource IDs, nearby text, and corner into clear spoken labels
        val viewId = runCatching { node.viewIdResourceName.orEmpty() }.getOrDefault("")
        val nodeBox = LabelTransformer.BoundsBox(bounds.left, bounds.top, bounds.right, bounds.bottom)
        val isInteractiveAny = isButton || isControl || isEditable || node.isClickable || node.isLongClickable
        val (inToolbar, inDialog) = detectContainerContext(node)
        val nearbyTexts = if (rawLabel.trim().length <= 3 || isInteractiveAny || isImage) {
            collectNearbyTexts(node, nodeBox)
        } else {
            emptyList()
        }
        val label = LabelTransformer.resolveLabel(
            LabelTransformer.ContextHint(
                rawLabel = rawLabel,
                viewIdResourceName = viewId,
                className = className,
                bounds = nodeBox,
                screenBounds = screenBounds,
                nearbyTexts = nearbyTexts,
                isInteractive = isInteractiveAny,
                isEditable = isEditable,
                isImage = isImage,
                isInsideDialog = inDialog,
                isInsideToolbar = inToolbar,
                includeCornerPosition = verbosity.speakScreenCornerPosition
            )
        )

        val sliderFraction = rangeInfo?.let { r ->
            val span = (r.max - r.min)
            if (span > 0f) ((r.current - r.min) / span).coerceIn(0f, 1f) else 0f
        }

        val roleName: String
        val stateSuffix: String
        val earconType: EarconType
        val category: String

        when {
            disabled && (isButton || isControl || isEditable) -> {
                roleName = when {
                    isEditable -> "Disabled edit box"
                    isSwitch -> "Disabled switch"
                    isCheckbox -> "Disabled checkbox"
                    else -> "Disabled button"
                }
                stateSuffix = "disabled"
                earconType = EarconType.DISABLED
                category = "Controls"
            }
            isEditable -> {
                val hasText = !node.text.isNullOrBlank()
                roleName = "Edit box"
                stateSuffix = if (hasText) "" else "empty"
                earconType = if (hasText) EarconType.EDIT_FILLED else EarconType.EDIT_EMPTY
                category = "Edit Boxes"
            }
            isSwitch -> {
                val on = node.isChecked
                roleName = "Switch"
                stateSuffix = if (on) "on" else "off"
                earconType = if (on) EarconType.SWITCH_ON else EarconType.SWITCH_OFF
                category = "Controls"
            }
            isRadio -> {
                val selected = node.isChecked || node.isSelected
                roleName = "Radio button"
                stateSuffix = if (selected) "selected" else "not selected"
                earconType = if (selected) EarconType.RADIO_SELECTED else EarconType.RADIO_UNSELECTED
                category = "Controls"
            }
            isCheckbox || node.isCheckable -> {
                val checked = node.isChecked
                roleName = "Checkbox"
                stateSuffix = if (checked) "checked" else "unchecked"
                earconType = if (checked) EarconType.CHECKBOX_CHECKED else EarconType.CHECKBOX_UNCHECKED
                category = "Controls"
            }
            isSlider -> {
                val pct = ((sliderFraction ?: 0f) * 100f).toInt()
                roleName = "Slider"
                stateSuffix = "$pct percent"
                earconType = EarconType.SLIDER
                category = "Controls"
            }
            isTab -> {
                val selected = node.isSelected
                roleName = "Tab"
                stateSuffix = if (selected) "selected" else "not selected"
                earconType = if (selected) EarconType.TAB_SELECTED else EarconType.TAB_UNSELECTED
                category = "Controls"
            }
            headingLevel > 0 -> {
                roleName = if (headingLevel in 1..3) "Heading level $headingLevel" else "Heading"
                stateSuffix = ""
                earconType = EarconType.HEADING
                category = "Headings"
            }
            isLink -> {
                roleName = "Link"
                stateSuffix = ""
                earconType = EarconType.LINK
                category = "Links"
            }
            isButton -> {
                roleName = "Button"
                stateSuffix = if (node.isSelected) "selected" else ""
                earconType = EarconType.BUTTON
                category = "Buttons"
            }
            isImage -> {
                roleName = if (rawLabel.equals("Image", true) && settings.readDecorativeImages) "Decorative image" else "Image"
                stateSuffix = ""
                earconType = EarconType.IMAGE
                category = "Images"
            }
            isListItem -> {
                roleName = "List item"
                stateSuffix = ""
                earconType = EarconType.LIST_ITEM
                category = "Items"
            }
            else -> {
                roleName = "Text"
                stateSuffix = ""
                earconType = EarconType.LIST_ITEM
                category = "Items"
            }
        }

        val nodeHint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { node.hintText?.toString()?.trim().orEmpty() }.getOrDefault("")
        } else ""
        val nodeDesc = runCatching { node.contentDescription?.toString()?.trim().orEmpty() }.getOrDefault("")
        val isUnlabeledIcon = rawLabel.isBlank() ||
            label.startsWith("Unlabeled button", ignoreCase = true) ||
            label.startsWith("Unknown button", ignoreCase = true) ||
            label.equals("Unlabelled button", ignoreCase = true) ||
            label.equals("Unlabelled item", ignoreCase = true) ||
            (isImage && rawLabel.isBlank() && nodeDesc.isBlank() && node.text.isNullOrBlank())
        val detailedDesc = when {
            nodeDesc.isNotBlank() && !nodeDesc.equals(label, ignoreCase = true) && !nodeDesc.equals(rawLabel, ignoreCase = true) -> nodeDesc
            else -> ""
        }

        return RawCandidate(
            node = node,
            bounds = bounds,
            label = label,
            stateSuffix = stateSuffix,
            roleName = roleName,
            earconType = earconType,
            sliderFraction = sliderFraction,
            headingLevel = headingLevel,
            isButton = isButton,
            isLink = isLink,
            isControl = isControl,
            isEditable = isEditable,
            isImage = isImage,
            isList = isList,
            isLandmark = isLandmark,
            isDisabled = disabled,
            isClickable = node.isClickable || node.isLongClickable,
            category = category,
            hintText = nodeHint,
            detailedDescription = detailedDesc,
            isToggleable = isSwitch || isCheckbox || isRadio || node.isCheckable,
            isUnlabeledIcon = isUnlabeledIcon
        )
    }

    private fun detectContainerContext(node: AccessibilityNodeInfo): Pair<Boolean, Boolean> {
        var inToolbar = false
        var inDialog = false
        var parent = runCatching { node.parent }.getOrNull()
        var depth = 0
        while (parent != null && depth < 4) {
            val cls = parent.className?.toString()?.lowercase().orEmpty()
            val role = runCatching {
                parent.extras?.getCharSequence("AccessibilityNodeInfo.roleDescription")?.toString()?.lowercase().orEmpty()
            }.getOrDefault("")
            val pane = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { parent.paneTitle?.toString()?.lowercase().orEmpty() }.getOrDefault("")
            } else ""
            if (cls.contains("toolbar") || cls.contains("actionbar") || role.contains("toolbar") || role.contains("banner")) {
                inToolbar = true
            }
            if (cls.contains("dialog") || cls.contains("alertdialog") || cls.contains("bottomsheet") ||
                role.contains("dialog") || pane.contains("dialog") || pane.contains("sheet")
            ) {
                inDialog = true
            }
            parent = runCatching { parent.parent }.getOrNull()
            depth++
        }
        return inToolbar to inDialog
    }

    private fun collectNearbyTexts(node: AccessibilityNodeInfo, targetBox: LabelTransformer.BoundsBox): List<String> {
        val texts = mutableListOf<String>()
        val parent = runCatching { node.parent }.getOrNull() ?: return texts
        val count = runCatching { parent.childCount }.getOrDefault(0).coerceAtMost(12)
        for (i in 0 until count) {
            val sibling = runCatching { parent.getChild(i) }.getOrNull() ?: continue
            if (sibling == node) continue
            val sibRect = Rect()
            runCatching { sibling.getBoundsInScreen(sibRect) }
            val sibBox = LabelTransformer.BoundsBox(sibRect.left, sibRect.top, sibRect.right, sibRect.bottom)
            if (sibBox.isValid && LabelTransformer.isNearby(targetBox, sibBox)) {
                val t = extractDirectLabel(sibling)
                if (t.isNotBlank()) texts.add(t)
            }
        }
        return texts
    }

    private fun buildSpokenText(
        cand: RawCandidate,
        label: String,
        positionText: String,
        detailLevel: FocusDetailLevel,
        verbosity: VerbositySettings
    ): String {
        val sliderPct = cand.sliderFraction?.let { (it * 100f).toInt() }
        return VerbosityFormatter.formatItem(
            VerbosityFormatter.ItemSpeechInput(
                label = label,
                roleName = cand.roleName,
                stateSuffix = cand.stateSuffix,
                positionText = positionText,
                hintText = cand.hintText,
                detailedDescription = cand.detailedDescription,
                sliderPercent = sliderPct,
                isInteractive = cand.isButton || cand.isControl || cand.isLink || cand.isEditable || cand.isClickable,
                isToggleable = cand.isToggleable,
                isEditable = cand.isEditable,
                isDisabled = cand.isDisabled,
                isUnlabeledIcon = cand.isUnlabeledIcon,
                isHeading = cand.headingLevel > 0,
                isControl = cand.isControl,
                isLink = cand.isLink,
                isImage = cand.isImage,
                forceDetailed = detailLevel == FocusDetailLevel.DETAILED
            ),
            verbosity
        )
    }

    private fun detectHeadingLevel(node: AccessibilityNodeInfo): Int {
        val isHeadingFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) node.isHeading else false
        val extras = node.extras
        val ariaLevel = extras?.getInt("AccessibilityNodeInfo.ariaLevel", 0) ?: 0
        val headingHint = extras?.getInt("headingLevel", 0) ?: 0
        if (ariaLevel in 1..6) return ariaLevel.coerceAtMost(3)
        if (headingHint in 1..6) return headingHint.coerceAtMost(3)
        if (isHeadingFlag) {
            val h = Rect().also { node.getBoundsInScreen(it) }.height()
            return when {
                h >= 120 -> 1
                h >= 82 -> 2
                else -> 3
            }
        }
        val roleDesc = extras?.getCharSequence("AccessibilityNodeInfo.roleDescription")?.toString()?.lowercase().orEmpty()
        if (roleDesc.contains("heading")) {
            return when {
                roleDesc.contains("1") -> 1
                roleDesc.contains("2") -> 2
                roleDesc.contains("3") -> 3
                else -> 2
            }
        }
        return 0
    }

    private fun isLandmarkNode(node: AccessibilityNodeInfo): Boolean {
        val paneTitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            node.paneTitle?.toString()?.trim().orEmpty()
        } else ""
        if (paneTitle.isNotBlank()) return true
        val roleDesc = node.extras?.getCharSequence("AccessibilityNodeInfo.roleDescription")?.toString()?.lowercase().orEmpty()
        return roleDesc.contains("region") || roleDesc.contains("navigation") ||
            roleDesc.contains("banner") || roleDesc.contains("landmark") ||
            roleDesc.contains("toolbar") || roleDesc.contains("main") ||
            node.className?.toString()?.lowercase()?.contains("toolbar") == true
    }

    private fun isImageClass(className: String): Boolean {
        val lower = className.lowercase()
        return lower.contains("imageview") || lower.contains("imagebutton")
    }

    private fun isPureNoiseText(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return true
        return trimmed.all { it == '•' || it == '·' || it == '|' || it == '-' || it == '_' || it == '/' }
    }

    /**
     * Visual reading order: group items into horizontal rows when their vertical centers are close,
     * then read left-to-right within each row.
     */
    private fun sortVisually(items: List<RawCandidate>): List<RawCandidate> {
        if (items.size <= 1) return items
        val byTop = items.sortedBy { it.bounds.centerY() }
        val rows = mutableListOf<MutableList<RawCandidate>>()
        for (item in byTop) {
            val cy = item.bounds.centerY()
            val h = item.bounds.height().coerceAtLeast(1)
            val matchingRow = rows.lastOrNull { row ->
                val ref = row.first()
                val refH = ref.bounds.height().coerceAtLeast(1)
                val tolerance = (minOf(h, refH) * 0.55f).coerceAtLeast(18f)
                abs(cy - ref.bounds.centerY()) <= tolerance
            }
            if (matchingRow != null) {
                matchingRow.add(item)
            } else {
                rows.add(mutableListOf(item))
            }
        }
        return rows.flatMap { row -> row.sortedBy { it.bounds.left } }
    }

    private fun removeDuplicateOverlaps(items: List<RawCandidate>): List<RawCandidate> {
        val out = mutableListOf<RawCandidate>()
        for (item in items) {
            val dup = out.any { existing ->
                existing.bounds == item.bounds &&
                    existing.label.equals(item.label, ignoreCase = true) &&
                    existing.isClickable == item.isClickable
            }
            if (!dup) out.add(item)
        }
        return out
    }

    private fun groupSimilarStops(items: List<RawCandidate>): List<Pair<RawCandidate, Int>> {
        if (items.isEmpty()) return emptyList()
        val result = mutableListOf<Pair<RawCandidate, Int>>()
        var i = 0
        while (i < items.size) {
            val current = items[i]
            if (current.isButton || current.isEditable || current.isControl || current.isLink || current.headingLevel > 0) {
                result.add(current to 1)
                i++
                continue
            }
            var count = 1
            while (i + count < items.size) {
                val next = items[i + count]
                if (next.label.equals(current.label, ignoreCase = true) &&
                    next.roleName == current.roleName &&
                    !next.isClickable
                ) {
                    count++
                } else {
                    break
                }
            }
            result.add(current to count)
            i += count
        }
        return result
    }
}
