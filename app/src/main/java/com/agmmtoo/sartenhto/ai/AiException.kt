package com.agmmtoo.sartenhto.ai

import androidx.annotation.StringRes
import com.agmmtoo.sartenhto.R

enum class AiProblem(@StringRes val message: Int) {
    Offline(R.string.ai_error_offline),
    BadKey(R.string.ai_error_key),
    Region(R.string.ai_error_region),
    /** Out of credit, or over a limit that waiting a few seconds doesn't help with. */
    Limit(R.string.ai_error_limit),
    Busy(R.string.ai_error_busy),
    NoSuchModel(R.string.ai_error_model),
    Refused(R.string.ai_error_refused),
    /** More than the model or the account takes in one request. */
    TooLong(R.string.ai_error_too_long),
    BadReply(R.string.ai_error_reply),
    Other(R.string.ai_error_other),
}

/** [detail] is what the provider said. It can quote the user's text, so show it but never log it. */
class AiException(val problem: AiProblem, val detail: String? = null) : Exception(problem.name)
