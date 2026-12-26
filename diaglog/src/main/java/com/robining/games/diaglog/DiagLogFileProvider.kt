package com.robining.games.diaglog

import androidx.core.content.FileProvider

/**
 * Dedicated [FileProvider] subclass for `:diaglog` ZIP exports to avoid manifest collisions
 * with host apps or third-party SDK providers.
 */
public class DiagLogFileProvider : FileProvider()
