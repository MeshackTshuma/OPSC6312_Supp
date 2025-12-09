package com.example.mytrueweatherapp

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButtonToggleGroup
import kotlinx.coroutines.launch
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private val apiKey = "c380ef9d7e958862d2b880318f12c7f1"
    private lateinit var weatherDao: WeatherDao
    private lateinit var sharedPreferences: SharedPreferences

    override fun attachBaseContext(newBase: Context) {
        sharedPreferences = newBase.getSharedPreferences("WeatherAppPrefs", MODE_PRIVATE)
        val language = sharedPreferences.getString("SelectedLanguage", "en") ?: "en"
        val locale = Locale(language)
        val config = Configuration(newBase.resources.configuration)
        config.setLocale(locale)
        val context = newBase.createConfigurationContext(config)
        super.attachBaseContext(context)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        weatherDao = AppDatabase.getDatabase(this).weatherDao()

        val inputCity = findViewById<EditText>(R.id.inputcity)
        val inputProvince = findViewById<EditText>(R.id.inputprovince)
        val btnGetWeather = findViewById<Button>(R.id.Getweatherbutton)
        val textResult = findViewById<TextView>(R.id.textResult)
        val languageToggle = findViewById<MaterialButtonToggleGroup>(R.id.language_toggle_group)

        // Set the correct button as checked based on current language
        val currentLang = sharedPreferences.getString("SelectedLanguage", "en")
        if (currentLang == "ts") {
            languageToggle.check(R.id.btn_ts)
        } else {
            languageToggle.check(R.id.btn_en)
        }

        languageToggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                val lang = when (checkedId) {
                    R.id.btn_ts -> "ts"
                    else -> "en"
                }
                // Only recreate if the language is actually different
                if (lang != sharedPreferences.getString("SelectedLanguage", "en")) {
                    setLocale(lang)
                }
            }
        }

        btnGetWeather.setOnClickListener {
            val city = inputCity.text.toString().trim()
            val province = inputProvince.text.toString().trim()
            val query = if (province.isNotEmpty()) "$city,$province" else city

            if (city.isEmpty()) {
                textResult.text = getString(R.string.please_enter_city)
                return@setOnClickListener
            }

            lifecycleScope.launch {
                // First, try to get data from cache
                val cachedWeather = weatherDao.getWeather(city)
                if (cachedWeather != null) {
                    displayWeatherData(cachedWeather)
                }

                // Then, if online, fetch from API and update cache
                if (isNetworkAvailable()) {
                    fetchWeatherFromApi(query, city)
                } else if (cachedWeather == null) {
                    textResult.text = "Offline and no cached data available."
                }
            }
        }
    }

    private fun fetchWeatherFromApi(query: String, city: String) {
        RetrofitClient.instance.getWeather(query, apiKey)
            .enqueue(object : Callback<WeatherResponse> {
                override fun onResponse(
                    call: Call<WeatherResponse>,
                    response: Response<WeatherResponse>
                ) {
                    if (response.isSuccessful) {
                        val weather = response.body()
                        val weatherCache = WeatherCache(
                            city = city,
                            temperature = weather?.main?.temp?.toDouble(),
                            description = weather?.weather?.get(0)?.description,
                            humidity = weather?.main?.humidity,
                            timestamp = System.currentTimeMillis()
                        )
                        lifecycleScope.launch {
                            weatherDao.insertWeather(weatherCache)
                            displayWeatherData(weatherCache)
                        }
                    } else {
                        findViewById<TextView>(R.id.textResult).text = getString(R.string.city_not_found)
                    }
                }

                override fun onFailure(call: Call<WeatherResponse>, t: Throwable) {
                    findViewById<TextView>(R.id.textResult).text = "${getString(R.string.error_prefix)}: ${t.localizedMessage}"
                }
            })
    }

    private fun displayWeatherData(weather: WeatherCache) {
        val textResult = findViewById<TextView>(R.id.textResult)
        textResult.text = """
            ${getString(R.string.result_city)}: ${weather.city}
            ${getString(R.string.result_temperature)}: ${weather.temperature}°C
            ${getString(R.string.result_description)}: ${weather.description}
            ${getString(R.string.result_humidity)}: ${weather.humidity}%
        """.trimIndent()
    }

    private fun isNetworkAvailable(): Boolean {
        val connectivityManager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = connectivityManager.activeNetwork ?: return false
        val networkCapabilities = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return false
        return when {
            networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> true
            networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> true
            networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> true
            else -> false
        }
    }

    private fun setLocale(languageCode: String) {
        sharedPreferences.edit().putString("SelectedLanguage", languageCode).apply()
        recreate()
    }
}
