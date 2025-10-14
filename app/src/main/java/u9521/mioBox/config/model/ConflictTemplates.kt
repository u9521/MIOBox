@file:Suppress("unused")

package u9521.mioBox.config.model

/**
 * Templates for common conflict detection scenarios.
 *
 * These templates return a [ConflictChecker] `(selfKey, lookup) -> List<ConflictResult>`,
 * which can be directly passed to `conflictCheck(...)` within the DSL.
 *
 * Usage example:
 * ```
 * switch(Keys.hideNetworkSpeed, name = "Hide Network Speed".t) {
 *     conflictCheck(mutuallyExclusive(Keys.dualRowNetworkSpeed, "Cannot enable both simultaneously".t))
 * }
 *
 * intInput(Keys.qsColumns, name = "Columns".t) {
 *     conflictCheck(intMustInRange(Keys.qsColumns, 2..6, "Columns must be between 2 and 6".t))
 * }
 * ```
 */
object ConflictTemplates {


    /**
     * Hard Mutually Exclusive: If both the current node and the target node are true, it results in a HARD conflict.
     * The suggested value will be to turn OFF the target node.
     *
     * @param targetKey  The key of the conflicting target node.
     * @param message    The message describing the conflict.
     */
    fun mutuallyExclusive(
        targetKey: BoolKey,
        message: UiText,
    ): ConflictChecker = { selfKey, lookup ->
        val selfOn = lookup.boolForNode(selfKey)
        val targetOn = lookup[targetKey]
        if (selfOn && targetOn) {
            listOf(
                ConflictResult(
                    level = ConflictLevel.HARD,
                    sourceNodeKey = selfKey,
                    targetNodeKey = targetKey.name,
                    message = message,
                    suggestedValue = SuggestedValue.BoolValue(false),
                ),
            )
        } else emptyList()
    }

    /**
     * Soft Mutually Exclusive: If both are true, it results in a SOFT warning without enforcing a fix.
     */
    fun softMutuallyExclusive(
        targetKey: BoolKey,
        message: UiText,
    ): ConflictChecker = { selfKey, lookup ->
        val selfOn = lookup.boolForNode(selfKey)
        val targetOn = lookup[targetKey]
        if (selfOn && targetOn) {
            listOf(
                ConflictResult(
                    level = ConflictLevel.SOFT,
                    sourceNodeKey = selfKey,
                    targetNodeKey = targetKey.name,
                    message = message,
                ),
            )
        } else emptyList()
    }


    /**
     * Hard Requirement: If the current node is true but the target is false, it results in a HARD conflict.
     * The suggested value will be to turn ON the target node.
     */
    fun requires(
        targetKey: BoolKey,
        message: UiText,
    ): ConflictChecker = { selfKey, lookup ->
        val selfOn = lookup.boolForNode(selfKey)
        val targetOn = lookup[targetKey]
        if (selfOn && !targetOn) {
            listOf(
                ConflictResult(
                    level = ConflictLevel.HARD,
                    sourceNodeKey = selfKey,
                    targetNodeKey = targetKey.name,
                    message = message,
                    suggestedValue = SuggestedValue.BoolValue(true),
                ),
            )
        } else emptyList()
    }

    /**
     * Soft Requirement: Warns the user if the target node is false while the current is true.
     */
    fun softRequires(
        targetKey: BoolKey,
        message: UiText,
    ): ConflictChecker = { selfKey, lookup ->
        val selfOn = lookup.boolForNode(selfKey)
        val targetOn = lookup[targetKey]
        if (selfOn && !targetOn) {
            listOf(
                ConflictResult(
                    level = ConflictLevel.SOFT,
                    sourceNodeKey = selfKey,
                    targetNodeKey = targetKey.name,
                    message = message,
                ),
            )
        } else emptyList()
    }


    /**
     * Strict Int Range: Results in a HARD conflict if the value falls outside the specified range.
     * Suggests clamping the value to the nearest valid bound.
     */
    fun intMustInRange(
        key: IntKey,
        range: IntRange,
        message: UiText,
    ): ConflictChecker = { selfKey, lookup ->
        val value = lookup[key]
        if (value !in range) {
            val clamped = value.coerceIn(range)
            listOf(
                ConflictResult(
                    level = ConflictLevel.HARD,
                    sourceNodeKey = selfKey,
                    targetNodeKey = selfKey, // Applies to itself
                    message = message,
                    suggestedValue = SuggestedValue.IntValue(clamped),
                ),
            )
        } else emptyList()
    }

    /**
     * Soft Int Range: Results in a SOFT warning if the value is outside the recommended range.
     */
    fun intShouldInRange(
        key: IntKey,
        range: IntRange,
        message: UiText,
    ): ConflictChecker = { selfKey, lookup ->
        val value = lookup[key]
        if (value !in range) {
            listOf(
                ConflictResult(
                    level = ConflictLevel.SOFT,
                    sourceNodeKey = selfKey,
                    targetNodeKey = selfKey,
                    message = message,
                ),
            )
        } else emptyList()
    }


    /**
     * Regex Validation: Results in a HARD conflict if the string does not match the pattern.
     *
     * @param key      The SP key of the string.
     * @param pattern  The Regex pattern it must match.
     * @param message  The message describing the conflict.
     * @param fallback The fallback string to suggest if validation fails.
     */
    fun stringMustMatch(
        key: StringKey,
        pattern: Regex,
        message: UiText,
        fallback: String,
    ): ConflictChecker = { selfKey, lookup ->
        val value = lookup[key]
        if (value.isNotEmpty() && !pattern.matches(value)) {
            listOf(
                ConflictResult(
                    level = ConflictLevel.HARD,
                    sourceNodeKey = selfKey,
                    targetNodeKey = selfKey,
                    message = message,
                    suggestedValue = SuggestedValue.StringValue(fallback),
                ),
            )
        } else emptyList()
    }


    /**
     * Combines multiple ConflictCheckers into one.
     * Evaluates all of them and merges the results.
     *
     * ```
     * conflictCheck(combine(
     *     mutuallyExclusive(Keys.a, "Conflicts with A".t),
     *     requires(Keys.b, "Requires B to be ON".t)
     * ))
     * ```
     */
    fun combine(vararg checkers: ConflictChecker): ConflictChecker = { selfKey, lookup ->
        checkers.flatMap { it(selfKey, lookup) }
    }
}
