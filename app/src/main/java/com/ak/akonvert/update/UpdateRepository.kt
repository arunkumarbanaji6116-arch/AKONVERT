package com.ak.akonvert.update

import com.ak.akonvert.update.model.UpdateInfo

interface UpdateRepository {
    suspend fun fetchLatestRelease(): Result<UpdateInfo>
}

class UpdateRepositoryImpl(
    private val releaseService: GitHubReleaseService = GitHubReleaseServiceImpl()
) : UpdateRepository {

    override suspend fun fetchLatestRelease(): Result<UpdateInfo> = runCatching {
        val rawJson = releaseService.fetchLatestReleaseJson()
        GitHubReleaseParser.parseRelease(rawJson)
    }
}
