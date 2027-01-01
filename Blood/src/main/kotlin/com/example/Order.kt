// Start order of providers (pure logic)
package com.example

/** Numbered providers first, in their number order, then working ones, then the rest. */
fun <T> startOrder(all: List<T>, numbered: List<String>, working: (T) -> Boolean, name: (T) -> String): List<T> =
    all.sortedWith(compareBy<T> { numbered.indexOf(name(it)).let { i -> if (i < 0) Int.MAX_VALUE else i } }
        .thenBy { if (working(it)) 0 else 1 })

/** Gives the next number, or removes it so that later numbers move up. */
fun toggleNumber(numbered: List<String>, name: String): List<String> =
    if (name in numbered) numbered - name else numbered + name
