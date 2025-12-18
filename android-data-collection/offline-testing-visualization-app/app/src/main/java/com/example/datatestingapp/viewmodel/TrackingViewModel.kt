package com.example.datatestingapp.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.datatestingapp.repository.TrackingRepository
import kotlinx.coroutines.launch
import java.io.InputStream

class TrackingViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = TrackingRepository()
    
    private val _importResult = MutableLiveData<ImportState>()
    val importResult: LiveData<ImportState> = _importResult
    
    companion object {
        private const val TAG = "TrackingViewModel"
    }

    sealed class ImportState {
        data class Success(val result: TrackingRepository.ImportResult) : ImportState()
        data class Error(val message: String) : ImportState()
    }

    fun importCsvData(inputStream: InputStream) {
        viewModelScope.launch {
            try {
                Log.d(TAG, "Starting CSV import")
                val result = repository.importCsvData(inputStream)
                _importResult.postValue(ImportState.Success(result))
                Log.d(TAG, "CSV import completed successfully")
            } catch (e: Exception) {
                Log.e(TAG, "Error importing CSV: ${e.message}")
                e.printStackTrace()
                _importResult.postValue(ImportState.Error(e.message ?: "Unknown error occurred"))
            }
        }
    }
} 