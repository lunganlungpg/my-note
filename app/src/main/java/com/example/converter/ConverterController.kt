package com.example.converter

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** State and actions of the unit converter. */
class ConverterController(
    private val scope: CoroutineScope,
    private val ratesRepository: CurrencyRatesRepository,
    private val showMessage: (String) -> Unit,
) {
    private val _state = MutableStateFlow(UnitConverterUiState().withRates(ratesRepository.loadCachedOrDefault()))
    val state: StateFlow<UnitConverterUiState> = _state.asStateFlow()

    private var refreshJob: Job? = null

    private fun UnitConverterUiState.withRates(rates: CurrencyRatesSnapshot) = copy(
        usdRates = rates.usdRates,
        ratesAreLive = rates.isLive,
        ratesStatusLabel = rates.sourceLabel,
        ratesUpdatedAtMs = rates.updatedAtMillis,
        isRefreshingRates = false,
    )

    fun open(category: UnitCategory? = null) {
        _state.update { it.copy(isOpen = true) }
        category?.let(::selectCategory)
        refreshIfOld()
    }

    fun close() = _state.update { it.copy(isOpen = false) }

    fun selectCategory(category: UnitCategory) {
        _state.update { current ->
            if (current.category == category) {
                current
            } else {
                val (from, to) = UnitConversionEngine.defaultUnitPair(category)
                current.copy(category = category, fromUnitId = from, toUnitId = to)
            }
        }
        refreshIfOld()
    }

    private fun refreshIfOld() {
        val s = _state.value
        if (s.category == UnitCategory.CURRENCY && !CurrencyRatesRepository.isFresh(s.ratesUpdatedAtMs)) refreshRates(silent = true)
    }

    /** Keeps digits, one decimal point and a leading minus. */
    fun setInput(raw: String) {
        val out = StringBuilder()
        for (ch in raw.replace('−', '-').replace(',', '.')) {
            when {
                ch.isDigit() && ch in '0'..'9' -> out.append(ch)
                ch == '.' && '.' !in out -> out.append(ch)
                ch == '-' && out.isEmpty() -> out.append(ch)
            }
        }
        _state.update { it.copy(inputText = out.toString().take(18)) }
    }

    fun negate() = _state.update { s ->
        val text = s.inputText
        s.copy(inputText = if (text.startsWith("-")) text.drop(1) else if (text == "0") text else "-$text")
    }

    fun selectFrom(unitId: String) = _state.update { s ->
        val id = UnitConversionEngine.findUnit(s.category, unitId).id
        s.copy(fromUnitId = id, toUnitId = if (id == s.toUnitId) s.fromUnitId else s.toUnitId)
    }

    fun selectTo(unitId: String) = _state.update { s ->
        val id = UnitConversionEngine.findUnit(s.category, unitId).id
        s.copy(toUnitId = id, fromUnitId = if (id == s.fromUnitId) s.toUnitId else s.fromUnitId)
    }

    fun swap() = _state.update { it.copy(fromUnitId = it.toUnitId, toUnitId = it.fromUnitId) }

    fun refreshRates(silent: Boolean = false) {
        if (refreshJob?.isActive == true) return
        _state.update { it.copy(isRefreshingRates = true) }
        refreshJob = scope.launch {
            ratesRepository.fetchLiveRates()
                .onSuccess { rates ->
                    _state.update { it.withRates(rates) }
                    if (!silent) showMessage("Exchange rates updated")
                }
                .onFailure {
                    _state.update { it.copy(isRefreshingRates = false) }
                    if (!silent) showMessage("Couldn't download new rates. Check your connection.")
                }
        }
    }
}
