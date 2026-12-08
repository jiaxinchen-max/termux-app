/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.termux.ide.java

import com.itsaky.androidide.fuzzysearch.FuzzySearch
import com.termux.ide.java.MatchLevel.*

// Match levels and method extracted from the pinned upstream Completions.kt.
enum class MatchLevel {
  CASE_SENSITIVE_EQUAL,
  CASE_INSENSITIVE_EQUAL,
  CASE_SENSITIVE_PREFIX,
  CASE_INSENSITIVE_PREFIX,
  PARTIAL_MATCH,
  NO_MATCH
}

internal object JavaClassCompletionMatch {
    private const val DEFAULT_MIN_MATCH_RATIO = 59

    @JvmStatic
    @JvmOverloads
    fun matchLevel(
      candidate: String,
      partial: String,
      minMatchRatio: Int = DEFAULT_MIN_MATCH_RATIO
    ): MatchLevel {
      if (candidate.startsWith(partial)) {
        return if (candidate.length == partial.length) {
          CASE_SENSITIVE_EQUAL
        } else {
          CASE_SENSITIVE_PREFIX
        }
      }

      val lowerCandidate = candidate.lowercase()
      val lowerPartial = partial.lowercase()
      if (lowerCandidate.startsWith(lowerPartial)) {
        return if (lowerCandidate.length == lowerPartial.length) {
          CASE_INSENSITIVE_EQUAL
        } else {
          CASE_INSENSITIVE_PREFIX
        }
      }

      val ratio = FuzzySearch.ratio(candidate, partial)
      if (ratio > minMatchRatio) {
        return PARTIAL_MATCH
      }

      return NO_MATCH
    }
}
