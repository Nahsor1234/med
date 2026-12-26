// Small JSON helper
package com.example

import org.json.JSONArray
import org.json.JSONObject

/** The objects of an array; empty if there is no array. */
fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else List(length()) { getJSONObject(it) }
