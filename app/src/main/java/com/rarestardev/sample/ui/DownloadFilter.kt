package com.rarestardev.sample.ui

import com.rarestardev.turbodownloader.state.DownloadStatus

enum class DownloadFilter {
    ALL,
    ACTIVE,
    QUEUED,
    COMPLETED,
    FAILED
}

fun DownloadStatus.matches(filter: DownloadFilter): Boolean = when (filter) {
    DownloadFilter.ALL -> true
    DownloadFilter.ACTIVE -> this == DownloadStatus.RUNNING || this == DownloadStatus.PAUSED
    DownloadFilter.QUEUED -> this == DownloadStatus.QUEUED
    DownloadFilter.COMPLETED -> this == DownloadStatus.COMPLETED
    DownloadFilter.FAILED -> this == DownloadStatus.FAILED
}

fun DownloadFilter.emptyMessageRes(): Int = when (this) {
    DownloadFilter.ALL -> com.rarestardev.sample.R.string.empty_all
    DownloadFilter.ACTIVE -> com.rarestardev.sample.R.string.empty_active
    DownloadFilter.QUEUED -> com.rarestardev.sample.R.string.empty_queued
    DownloadFilter.COMPLETED -> com.rarestardev.sample.R.string.empty_completed
    DownloadFilter.FAILED -> com.rarestardev.sample.R.string.empty_failed
}

fun DownloadFilter.labelRes(): Int = when (this) {
    DownloadFilter.ALL -> com.rarestardev.sample.R.string.filter_all
    DownloadFilter.ACTIVE -> com.rarestardev.sample.R.string.filter_active
    DownloadFilter.QUEUED -> com.rarestardev.sample.R.string.filter_queued
    DownloadFilter.COMPLETED -> com.rarestardev.sample.R.string.filter_completed
    DownloadFilter.FAILED -> com.rarestardev.sample.R.string.filter_failed
}