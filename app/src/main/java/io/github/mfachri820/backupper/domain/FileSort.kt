package io.github.mfachri820.backupper.domain

/** Sort orders for file lists. [sql] matches FileSortSql in the DAO. */
enum class FileSort(val sql: Int) {
    DATE(0),
    SIZE(1),
    NAME(2),
}

enum class FileLayout { LIST, GRID }
