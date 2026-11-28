package com.dino.message.groupfeature.domain.usecase

import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.groupfeature.domain.model.Group
import com.dino.message.groupfeature.domain.repository.GroupDirectory
import kotlinx.coroutines.flow.flow

class ListGroupsUseCase constructor(
    private val repository: GroupDirectory,
) {
    fun execute() = flow<Resource<List<Group>>> {
        emit(Resource.Loading())
        emit(repository.listGroups())
    }
}
