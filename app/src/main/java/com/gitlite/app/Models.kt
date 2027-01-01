package com.gitlite.app

data class UserInfo(
    val login: String,
    val name: String,
    val avatarUrl: String
)

data class Repo(
    val owner: String,
    val name: String,
    val fullName: String,
    val description: String,
    val defaultBranch: String,
    val isPrivate: Boolean,
    val updatedAt: String,
    val stars: Int = 0
)

data class ReleaseAsset(
    val id: Long,
    val name: String,
    val size: Long,
    val downloadUrl: String
)

data class Release(
    val id: Long,
    val tagName: String,
    val name: String,
    val body: String,
    val publishedAt: String,
    val isPrerelease: Boolean,
    val assets: List<ReleaseAsset>
)

data class ContentItem(
    val name: String,
    val path: String,
    val type: String, // "file" or "dir"
    val sha: String,
    val size: Long
)

data class FileContent(
    val path: String,
    val sha: String,
    val text: String
)

data class WorkflowRun(
    val id: Long,
    val name: String,
    val status: String,      // queued, in_progress, completed
    val conclusion: String,  // success, failure, cancelled, etc.
    val branch: String,
    val createdAt: String,
    val updatedAt: String = "",
    val rawCreatedAt: String = "",
    val title: String = "",
    val number: Int = 0
)

data class WorkflowJob(
    val id: Long,
    val name: String,
    val status: String,
    val conclusion: String
)

data class Artifact(
    val id: Long,
    val name: String,
    val sizeInBytes: Long
)
