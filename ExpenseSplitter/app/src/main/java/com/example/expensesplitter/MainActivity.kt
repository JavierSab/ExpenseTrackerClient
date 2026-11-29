package com.example.expensesplitter

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels

class MainActivity : ComponentActivity() {

    private val sheetsViewModel: SheetsViewModel by viewModels()
    private val expenseViewModel: ExpenseViewModel by viewModels()
    private lateinit var authorizer: GoogleAuthorizer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        authorizer = GoogleAuthorizer(this) // must be created before the activity is started
        sheetsViewModel.authorizer = authorizer
        expenseViewModel.authorizer = authorizer
        sheetsViewModel.init(applicationContext)
        enableEdgeToEdge()
        setContent {
            AppTheme { AppRoot(sheetsViewModel, expenseViewModel) }
        }
    }

    override fun onDestroy() {
        authorizer.dispose()
        if (sheetsViewModel.authorizer === authorizer) sheetsViewModel.authorizer = null
        if (expenseViewModel.authorizer === authorizer) expenseViewModel.authorizer = null
        super.onDestroy()
    }
}
