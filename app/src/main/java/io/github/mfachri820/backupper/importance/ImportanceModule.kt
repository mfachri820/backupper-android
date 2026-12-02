package io.github.mfachri820.backupper.importance

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object ImportanceModule {
    /** Phase 3: rules only. Phase 5 replaces this with the composite (rules + Jev) classifier. */
    @Provides
    fun provideClassifier(): ImportanceClassifier = RuleBasedClassifier()
}
