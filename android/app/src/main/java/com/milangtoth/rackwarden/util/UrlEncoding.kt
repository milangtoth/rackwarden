package com.milangtoth.rackwarden.util

import java.net.URLEncoder

/** Encodes one part of a URL path, as `android.net.Uri.encode` does, without needing Android. */
fun encodePathSegment(value: String): String =
    URLEncoder.encode(value, "UTF-8").replace("+", "%20").replace("%7E", "~").replace("*", "%2A")
