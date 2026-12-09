/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.ivanchanping.safari26.errorpages

import android.content.Context
import java.net.URLEncoder

// The two helpers ErrorPages.kt / DefaultErrorStringsProvider.kt take from Firefox's support-ktx
// (support/ktx .../android/content/Context.kt and .../kotlin/String.kt, release branch).

/** Returns the name (label) of the application. */
internal val Context.appName: String
    get() = packageManager.getApplicationLabel(applicationInfo).toString()

/** Encodes the string as a URL query parameter value. */
internal fun String.urlEncode(): String = URLEncoder.encode(this, Charsets.UTF_8.name())
