package com.example.calculator

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import java.text.DecimalFormat
import java.util.Stack

data class CalculationHistory(
    val expression: String,
    val result: String
)

class CalculatorViewModel : ViewModel() {
    var expression by mutableStateOf("")
        private set

    var result by mutableStateOf("")
        private set

    var history by mutableStateOf<List<CalculationHistory>>(emptyList())
        private set

    var showHistory by mutableStateOf(false)
        private set

    private val decimalFormat = DecimalFormat("#,##0.########")

    fun onAction(action: CalculatorAction) {
        when (action) {
            is CalculatorAction.Number -> appendNumber(action.number)
            is CalculatorAction.Operator -> appendOperator(action.op)
            is CalculatorAction.Decimal -> appendDecimal()
            is CalculatorAction.Clear -> clearAll()
            is CalculatorAction.Backspace -> deleteLastChar()
            is CalculatorAction.Calculate -> evaluateExpression()
            is CalculatorAction.ToggleSign -> toggleSign()
            is CalculatorAction.Percentage -> applyPercentage()
            is CalculatorAction.ToggleHistory -> showHistory = !showHistory
            is CalculatorAction.ClearHistory -> history = emptyList()
            is CalculatorAction.UseHistoryItem -> {
                expression = action.item.result.replace(",", "")
                result = ""
                showHistory = false
            }
        }
    }

    private fun appendNumber(number: Int) {
        if (result.isNotEmpty() && expression.isEmpty()) {
            expression = number.toString()
            result = ""
        } else if (expression == "0") {
            expression = number.toString()
        } else {
            expression += number.toString()
        }
        updatePreview()
    }

    private fun appendOperator(op: String) {
        if (expression.isEmpty()) {
            if (result.isNotEmpty() && result != "Error") {
                expression = result.replace(",", "") + " " + op + " "
                result = ""
            } else if (op == "-") {
                expression = "-"
            }
            return
        }

        val trimmed = expression.trimEnd()
        if (trimmed.endsWith("+") || trimmed.endsWith("-") || trimmed.endsWith("×") || trimmed.endsWith("÷")) {
            val lastSpaceIdx = trimmed.lastIndexOf(" ")
            if (lastSpaceIdx >= 0) {
                expression = trimmed.substring(0, lastSpaceIdx) + " " + op + " "
            } else {
                expression = op + " "
            }
        } else {
            expression = "$trimmed $op "
        }
        updatePreview()
    }

    private fun appendDecimal() {
        if (expression.isEmpty() || expression.endsWith(" ")) {
            expression += "0."
        } else {
            val lastToken = expression.split(" ").last()
            if (!lastToken.contains(".")) {
                expression += "."
            }
        }
        updatePreview()
    }

    private fun clearAll() {
        expression = ""
        result = ""
    }

    private fun deleteLastChar() {
        if (expression.isNotEmpty()) {
            if (expression.endsWith(" ")) {
                expression = expression.dropLast(3)
            } else {
                expression = expression.dropLast(1)
            }
            updatePreview()
        }
    }

    private fun toggleSign() {
        if (expression.isEmpty()) return
        val tokens = expression.split(" ").toMutableList()
        val lastToken = tokens.lastOrNull() ?: return
        if (lastToken.isEmpty()) return

        val doubleVal = lastToken.toDoubleOrNull()
        if (doubleVal != null) {
            val inverted = (doubleVal * -1).let {
                if (it % 1 == 0.0) it.toLong().toString() else it.toString()
            }
            tokens[tokens.lastIndex] = inverted
            expression = tokens.joinToString(" ")
            updatePreview()
        }
    }

    private fun applyPercentage() {
        if (expression.isEmpty()) return
        val tokens = expression.split(" ").toMutableList()
        val lastToken = tokens.lastOrNull() ?: return
        val doubleVal = lastToken.toDoubleOrNull() ?: return

        val valPercent = doubleVal / 100.0
        tokens[tokens.lastIndex] = valPercent.toString()
        expression = tokens.joinToString(" ")
        updatePreview()
    }

    private fun updatePreview() {
        if (expression.isBlank()) {
            result = ""
            return
        }
        val calculated = evaluate(expression)
        if (calculated != null && !calculated.isNaN() && !calculated.isInfinite()) {
            result = decimalFormat.format(calculated)
        } else {
            result = ""
        }
    }

    private fun evaluateExpression() {
        if (expression.isBlank()) return
        val calculated = evaluate(expression)
        if (calculated != null) {
            if (calculated.isInfinite() || calculated.isNaN()) {
                result = "Error"
            } else {
                val formattedResult = decimalFormat.format(calculated)
                history = listOf(CalculationHistory(expression, formattedResult)) + history
                result = formattedResult
                expression = ""
            }
        }
    }

    private fun evaluate(expr: String): Double? {
        return try {
            val tokens = parseTokens(expr)
            if (tokens.isEmpty()) return null
            evaluateInfix(tokens)
        } catch (e: Exception) {
            null
        }
    }

    private fun parseTokens(expr: String): List<String> {
        val list = mutableListOf<String>()
        val rawTokens = expr.trim().split("\\s+".toRegex())
        for (tok in rawTokens) {
            if (tok.isNotEmpty()) {
                list.add(tok)
            }
        }
        return list
    }

    private fun evaluateInfix(tokens: List<String>): Double {
        val numStack = Stack<Double>()
        val opStack = Stack<String>()

        fun precedence(op: String): Int = when (op) {
            "×", "÷", "*" -> 2
            "+", "-" -> 1
            else -> 0
        }

        fun applyOp(op: String, b: Double, a: Double): Double = when (op) {
            "+" -> a + b
            "-" -> a - b
            "×", "*" -> a * b
            "÷", "/" -> if (b == 0.0) Double.NaN else a / b
            else -> 0.0
        }

        var i = 0
        while (i < tokens.size) {
            val tok = tokens[i]
            val num = tok.toDoubleOrNull()
            if (num != null) {
                numStack.push(num)
            } else if (tok in listOf("+", "-", "×", "÷", "*", "/")) {
                while (!opStack.isEmpty() && precedence(opStack.peek()) >= precedence(tok)) {
                    val op = opStack.pop()
                    if (numStack.size < 2) break
                    val b = numStack.pop()
                    val a = numStack.pop()
                    numStack.push(applyOp(op, b, a))
                }
                opStack.push(tok)
            }
            i++
        }

        while (!opStack.isEmpty()) {
            val op = opStack.pop()
            if (numStack.size < 2) break
            val b = numStack.pop()
            val a = numStack.pop()
            numStack.push(applyOp(op, b, a))
        }

        return if (numStack.isNotEmpty()) numStack.peek() else 0.0
    }
}

sealed interface CalculatorAction {
    data class Number(val number: Int) : CalculatorAction
    data class Operator(val op: String) : CalculatorAction
    object Decimal : CalculatorAction
    object Clear : CalculatorAction
    object Backspace : CalculatorAction
    object Calculate : CalculatorAction
    object ToggleSign : CalculatorAction
    object Percentage : CalculatorAction
    object ToggleHistory : CalculatorAction
    object ClearHistory : CalculatorAction
    data class UseHistoryItem(val item: CalculationHistory) : CalculatorAction
}