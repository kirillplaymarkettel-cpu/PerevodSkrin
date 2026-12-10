using System;
using System.Collections.Generic;
using System.IO;
using System.Text.Json;
using NestFlowCnc.Core.Models;

namespace NestFlowCnc.Core.IO;

public sealed class PresetStorageService
{
    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        WriteIndented = true,
        PropertyNameCaseInsensitive = true
    };

    public string StorageFilePath { get; }

    public PresetStorageService(string? customFilePath = null)
    {
        if (!string.IsNullOrWhiteSpace(customFilePath))
        {
            StorageFilePath = customFilePath;
        }
        else
        {
            string appData = Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData);
            string dir = Path.Combine(appData, "NestFlowCNC");
            StorageFilePath = Path.Combine(dir, "material_presets.json");
        }
    }

    public List<MaterialPreset> LoadOrCreateDefaults()
    {
        try
        {
            if (File.Exists(StorageFilePath))
            {
                string json = File.ReadAllText(StorageFilePath);
                var loaded = JsonSerializer.Deserialize<List<MaterialPreset>>(json, JsonOptions);
                if (loaded is { Count: > 0 })
                    return loaded;
            }
        }
        catch
        {
            // При повреждении JSON безопасно восстанавливаем стандартный набор пресетов
        }

        var defaults = MaterialPreset.CreateDefaults();
        Save(defaults);
        return defaults;
    }

    public void Save(IEnumerable<MaterialPreset> presets)
    {
        try
        {
            string? dir = Path.GetDirectoryName(StorageFilePath);
            if (!string.IsNullOrEmpty(dir) && !Directory.Exists(dir))
                Directory.CreateDirectory(dir);

            string json = JsonSerializer.Serialize(presets, JsonOptions);
            File.WriteAllText(StorageFilePath, json);
        }
        catch
        {
            // Исключаем падение UI при недоступности диска/прав записи
        }
    }
}
