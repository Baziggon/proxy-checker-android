package com.ejemplo.app

import android.app.Application

/**
 * Просто вход в приложение. Никаких обработчиков и экранов на старте:
 * экран собирает Главная, и раньше всё ломалось именно в этом месте.
 */
class Приложение : Application()
