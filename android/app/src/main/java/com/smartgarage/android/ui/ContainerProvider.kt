package com.smartgarage.android.ui

import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.CreationExtras
import com.smartgarage.android.AppContainer
import com.smartgarage.android.SmartGarageApp

/** Pulls the app's DI container from CreationExtras inside a ViewModel factory. */
val CreationExtras.appContainer: AppContainer
    get() = (this[APPLICATION_KEY] as SmartGarageApp).container
