            modelClass.isAssignableFrom(SettingsViewModel::class.java) ->
                SettingsViewModel(
                    moveRepository = moveRepository,
                    backupService = backupService,
                    smbSyncService = smbSyncService,
                    syncSettingsStore = syncSettingsStore,
                    settingsDataService = settingsDataService
                ) as T
