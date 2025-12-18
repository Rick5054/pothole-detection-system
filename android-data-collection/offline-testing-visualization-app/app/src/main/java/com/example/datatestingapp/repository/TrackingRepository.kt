package com.example.datatestingapp.repository

import android.os.Parcelable
import android.util.Log
import com.opencsv.CSVReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TrackingRepository {
    companion object {
        private const val TAG = "TrackingRepository"
        private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    }

    data class ImportResult(
        val totalRows: Int,
        val potholesFound: List<PotholeInfo>,
        val error: String? = null
    )

    @Parcelize
    data class PotholeInfo(
        val rowNumber: Int,
        val timestamp: Long,
        val latitude: Double,
        val longitude: Double,
        val rawValue: String
    ) : Parcelable {
        fun getFormattedTime(): String {
            return dateFormat.format(Date(timestamp * 1000)) // Convert seconds to milliseconds
        }
    }

    suspend fun importCsvData(inputStream: InputStream): ImportResult {
        return withContext(Dispatchers.IO) {
            try {
                // First try to read some bytes to verify the stream
                val buffered = inputStream.buffered()
                val firstBytes = ByteArray(1024)
                val bytesRead = buffered.read(firstBytes)
                Log.d(TAG, "First $bytesRead bytes as string: '${String(firstBytes.copyOf(bytesRead))}'")
                
                // Reset the stream
                buffered.reset()
                
                // Try different encodings if UTF-8 fails
                val encodings = listOf(Charsets.UTF_8, Charsets.ISO_8859_1, Charsets.UTF_16)
                var lastError: Exception? = null
                
                for (encoding in encodings) {
                    try {
                        Log.d(TAG, "Trying to read CSV with encoding: $encoding")
                        val result = tryReadWithEncoding(buffered, encoding)
                        if (result != null) {
                            return@withContext result
                        }
                    } catch (e: Exception) {
                        lastError = e
                        Log.w(TAG, "Failed to read CSV with encoding $encoding: ${e.message}")
                    }
                }
                
                // If we get here, none of the encodings worked
                val errorMsg = "Failed to read CSV with any encoding. Last error: ${lastError?.message}"
                Log.e(TAG, errorMsg)
                ImportResult(0, emptyList(), errorMsg)
                
            } catch (e: Exception) {
                val errorMsg = "Error analyzing CSV: ${e.message}"
                Log.e(TAG, errorMsg)
                e.printStackTrace()
                ImportResult(0, emptyList(), errorMsg)
            }
        }
    }

    private fun tryReadWithEncoding(buffered: InputStream, encoding: Charset): ImportResult? {
        InputStreamReader(buffered, encoding).use { reader ->
            CSVReader(reader).use { csvReader ->
                // Read and verify the header row
                Log.d(TAG, "Reading header row...")
                val headerRow = csvReader.readNext()?.also { row ->
                    if (row.isEmpty()) {
                        Log.w(TAG, "Header row is empty")
                        return null
                    }
                    
                    // Log found columns
                    Log.d(TAG, "Found ${row.size} columns:")
                    row.forEachIndexed { index, columnName ->
                        Log.d(TAG, "Column $index: '$columnName'")
                    }
                } ?: run {
                    Log.w(TAG, "Header row is null")
                    return null
                }
                
                // Find required column indices
                val columnIndices = findRequiredColumns(headerRow) ?: return null
                
                val (potholeColumnIndex, timestampIndex, latitudeIndex, longitudeIndex) = columnIndices

                Log.d(TAG, """
                    Found required columns:
                    - Potholes: column ${potholeColumnIndex + 1}
                    - Timestamp: column ${timestampIndex + 1}
                    - Latitude: column ${latitudeIndex + 1}
                    - Longitude: column ${longitudeIndex + 1}
                """.trimIndent())
                
                // Process all rows in a single pass
                return processRows(csvReader, potholeColumnIndex, timestampIndex, latitudeIndex, longitudeIndex)
            }
        }
    }

    private data class ColumnIndices(
        val potholeColumnIndex: Int,
        val timestampIndex: Int,
        val latitudeIndex: Int,
        val longitudeIndex: Int
    )

    private fun findRequiredColumns(headerRow: Array<String>): ColumnIndices? {
        val potholeColumnIndex = headerRow.indexOfFirst { it == "potholes" }
        if (potholeColumnIndex == -1) {
            val availableColumns = headerRow.joinToString("\n") { "- '$it'" }
            Log.w(TAG, """
                Could not find 'potholes' column.
                Available columns:
                $availableColumns
            """.trimIndent())
            return null
        }
        
        val timestampIndex = headerRow.indexOfFirst { it == "timestamp" }
        val latitudeIndex = headerRow.indexOfFirst { it == "latitude" }
        val longitudeIndex = headerRow.indexOfFirst { it == "longitude" }
        
        if (timestampIndex == -1 || latitudeIndex == -1 || longitudeIndex == -1) {
            Log.w(TAG, "Missing required columns")
            return null
        }

        return ColumnIndices(potholeColumnIndex, timestampIndex, latitudeIndex, longitudeIndex)
    }

    private fun parseTimestamp(value: String): Long {
        return try {
            // Remove any spaces and convert to lowercase
            val cleanValue = value.trim().lowercase(Locale.US)
            
            if (cleanValue.contains('e')) {
                // Handle scientific notation (e.g., "1.74017877803E9")
                val double = cleanValue.toDouble()
                double.toLong()
            } else {
                // Handle regular number
                cleanValue.toLong()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse timestamp: $value", e)
            System.currentTimeMillis() / 1000 // Fallback to current time in seconds
        }
    }

    private fun processRows(
        csvReader: CSVReader,
        potholeColumnIndex: Int,
        timestampIndex: Int,
        latitudeIndex: Int,
        longitudeIndex: Int
    ): ImportResult {
        var totalRows = 0
        val potholesFound = mutableListOf<PotholeInfo>()
        
        while (true) {
            val row = csvReader.readNext() ?: break
            totalRows++
            try {
                if (row.size <= potholeColumnIndex) {
                    Log.w(TAG, "Row $totalRows has too few columns: ${row.size} (expected > $potholeColumnIndex)")
                    continue
                }
                
                val rawPotholeValue = row[potholeColumnIndex].trim()
                val latitude = row[latitudeIndex].toDouble()
                val longitude = row[longitudeIndex].toDouble()
                Log.d(TAG, """
                    Row $totalRows:
                    - Location: Lat=${String.format(Locale.US, "%.6f", latitude)}, Long=${String.format(Locale.US, "%.6f", longitude)}
                    - Pothole value: '$rawPotholeValue'
                    -----------------------------
                """.trimIndent())
                
                if (rawPotholeValue.equals("true", ignoreCase = true)) {
                    try {
                        val timestamp = parseTimestamp(row[timestampIndex])
                        
                        potholesFound.add(PotholeInfo(totalRows, timestamp, latitude, longitude, rawPotholeValue))
                        Log.d(TAG, """
                            ✅ Found pothole at row $totalRows:
                            Raw value: '$rawPotholeValue'
                            Location: Lat=${String.format(Locale.US, "%.6f", latitude)}, Long=${String.format(Locale.US, "%.6f", longitude)}
                            Time: ${dateFormat.format(Date(timestamp * 1000))}
                            -----------------------------
                        """.trimIndent())
                    } catch (e: Exception) {
                        Log.w(TAG, """
                            Failed to parse values at row $totalRows:
                            Row data: ${row.joinToString(", ")}
                            Error: ${e.message}
                        """.trimIndent())
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, """
                    Error processing row $totalRows:
                    Row data: ${row.joinToString(", ")}
                    Error: ${e.message}
                """.trimIndent())
            }
        }
        
        // Print summary with more details
        val summary = """
            === CSV Analysis Results ===
            Total rows analyzed: $totalRows
            Number of potholes found: ${potholesFound.size}
            
            Potholes found in rows:
            ${potholesFound.joinToString("\n") { pothole ->
                """
                Row ${pothole.rowNumber}:
                - Location: Lat=${String.format(Locale.US, "%.6f", pothole.latitude)}, Long=${String.format(Locale.US, "%.6f", pothole.longitude)}
                - Time: ${pothole.getFormattedTime()}
                """.trimIndent()
            }}
            ========================
        """.trimIndent()
        Log.d(TAG, summary)
        
        return ImportResult(totalRows, potholesFound)
    }
} 