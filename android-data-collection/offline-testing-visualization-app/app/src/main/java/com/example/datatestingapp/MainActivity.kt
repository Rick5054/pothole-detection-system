package com.example.datatestingapp

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.datatestingapp.databinding.ActivityMainBinding
import com.example.datatestingapp.repository.TrackingRepository
import com.example.datatestingapp.viewmodel.TrackingViewModel
import kotlinx.coroutines.launch
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val viewModel: TrackingViewModel by viewModels()
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    private val getContent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { uri ->
                showLoading()
                lifecycleScope.launch {
                    try {
                        // Log the URI and file details
                        Log.d(TAG, "Selected file URI: $uri")
                        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                            cursor.moveToFirst()
                            val displayName = cursor.getString(cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME))
                            val sizeBytes = cursor.getLong(cursor.getColumnIndex(android.provider.OpenableColumns.SIZE))
                            Log.d(TAG, "File name: $displayName, size: $sizeBytes bytes")
                        }
                        
                        // Open and read the input stream
                        contentResolver.openInputStream(uri)?.let { inputStream ->
                            // Create a buffered stream that supports mark/reset
                            val bufferedStream = inputStream.buffered()
                            if (!bufferedStream.markSupported()) {
                                throw IOException("Input stream must support mark/reset")
                            }
                            
                            // Mark the start so we can reset after checking
                            bufferedStream.mark(Int.MAX_VALUE)
                            
                            viewModel.importCsvData(bufferedStream)
                        } ?: run {
                            hideLoading()
                            showError("Could not open the file")
                        }
                    } catch (e: Exception) {
                        hideLoading()
                        showError("Error reading file: ${e.message}")
                        Log.e(TAG, "Error reading file", e)
                    }
                }
            }
        }
    }

    private fun showLoading() {
        binding.loadingText.text = getString(R.string.importing_csv)
        binding.loadingOverlay.visibility = View.VISIBLE
        binding.resultsText.text = """
            Please wait while we:
            1. Read your CSV file
            2. Look for the 'potholes' column
            3. Find rows where potholes are marked as 'true'
            4. Analyze the results
            
            This may take a moment...
        """.trimIndent()
        binding.resultsText.visibility = View.VISIBLE
    }

    private fun hideLoading() {
        binding.loadingOverlay.visibility = View.GONE
        binding.resultsText.visibility = View.VISIBLE
    }

    private fun showError(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        binding.resultsText.text = "Error: $message"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setupButtons()
        observeViewModel()
    }

    private fun setupButtons() {
        binding.importButton.setOnClickListener {
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "text/*"
            }
            getContent.launch(intent)
        }
    }

    private fun observeViewModel() {
        viewModel.importResult.observe(this) { state ->
            hideLoading()
            when (state) {
                is TrackingViewModel.ImportState.Success -> showResults(state.result)
                is TrackingViewModel.ImportState.Error -> showError(state.message)
            }
        }
    }

    private fun showResults(result: TrackingRepository.ImportResult) {
        val message = StringBuilder()
        message.appendLine("=== CSV Analysis Results ===")
        
        if (result.error != null) {
            message.appendLine("❌ Error analyzing file:")
            message.appendLine(result.error)
            message.appendLine("\nPlease check that:")
            message.appendLine("1. The file is a valid CSV file")
            message.appendLine("2. The file contains a header row")
            message.appendLine("3. The file has these required columns:")
            message.appendLine("   - potholes")
            message.appendLine("   - timestamp")
            message.appendLine("   - latitude")
            message.appendLine("   - longitude")
            binding.viewMapButton.visibility = View.GONE
        } else {
            when {
                result.totalRows == 0 -> {
                    message.appendLine("No data found in CSV file.")
                    message.appendLine("Please check that:")
                    message.appendLine("1. The file is not empty")
                    message.appendLine("2. The file contains a header row")
                    message.appendLine("3. The file has a column named 'potholes'")
                    binding.viewMapButton.visibility = View.GONE
                }
                else -> {
                    message.appendLine("Total rows analyzed: ${result.totalRows}")
                    message.appendLine("Number of potholes found: ${result.potholesFound.size}")
                    
                    if (result.potholesFound.isNotEmpty()) {
                        message.appendLine("\nPotholes found at rows:")
                        result.potholesFound.forEach { pothole ->
                            message.appendLine("""
                                Row ${pothole.rowNumber}:
                                - Location: ${String.format(Locale.US, "%.6f", pothole.latitude)}, ${String.format(Locale.US, "%.6f", pothole.longitude)}
                                - Time: ${dateFormat.format(Date(pothole.timestamp))}
                            """.trimIndent())
                        }
                        binding.viewMapButton.visibility = View.VISIBLE
                        binding.viewMapButton.setOnClickListener {
                            startActivity(MapActivity.createIntent(this, result.potholesFound))
                        }
                    } else {
                        message.appendLine("\nNo potholes were found in the CSV file.")
                        message.appendLine("Note: Looking for 'true' values in the 'potholes' column")
                        binding.viewMapButton.visibility = View.GONE
                    }
                }
            }
        }
        
        binding.resultsText.text = message.toString()
        
        // Also show a toast with the summary
        val toast = when {
            result.error != null -> "Error: ${result.error}"
            result.totalRows == 0 -> "CSV file is empty or invalid"
            result.potholesFound.isEmpty() -> "No potholes found in ${result.totalRows} rows"
            result.potholesFound.size == 1 -> "Found 1 pothole in ${result.totalRows} rows"
            else -> "Found ${result.potholesFound.size} potholes in ${result.totalRows} rows"
        }
        Toast.makeText(this, toast, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}