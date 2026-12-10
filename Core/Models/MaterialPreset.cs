using System.Collections.Generic;

namespace NestFlowCnc.Core.Models;

public sealed class MaterialPreset
{
    public string Name { get; set; } = string.Empty;
    public double SheetWidthMm { get; set; }
    public double SheetHeightMm { get; set; }
    public double MarginLeftMm { get; set; } = 15.0;
    public double MarginRightMm { get; set; } = 15.0;
    public double MarginTopMm { get; set; } = 15.0;
    public double MarginBottomMm { get; set; } = 15.0;
    public double DefaultBitDiameterMm { get; set; } = 6.0;
    public double DefaultPartGapMm { get; set; } = 8.0;
    public double CuttingFeedMmPerMin { get; set; } = 3000.0;
    public double RapidFeedMmPerMin { get; set; } = 9000.0;
    public double AccelerationFactor { get; set; } = 1.25;

    public override string ToString() => $"{Name} ({SheetWidthMm:0}×{SheetHeightMm:0} мм)";

    public static List<MaterialPreset> CreateDefaults() => new()
    {
        new MaterialPreset
        {
            Name = "Фанера ФК 1525×1525",
            SheetWidthMm = 1525,
            SheetHeightMm = 1525,
            MarginLeftMm = 15,
            MarginRightMm = 15,
            MarginTopMm = 15,
            MarginBottomMm = 15,
            DefaultBitDiameterMm = 6.0,
            DefaultPartGapMm = 8.0,
            CuttingFeedMmPerMin = 3200,
            RapidFeedMmPerMin = 10000,
            AccelerationFactor = 1.25
        },
        new MaterialPreset
        {
            Name = "ПВХ вспененный 2050×3050",
            SheetWidthMm = 2050,
            SheetHeightMm = 3050,
            MarginLeftMm = 15,
            MarginRightMm = 15,
            MarginTopMm = 15,
            MarginBottomMm = 15,
            DefaultBitDiameterMm = 6.0,
            DefaultPartGapMm = 8.0,
            CuttingFeedMmPerMin = 5000,
            RapidFeedMmPerMin = 12000,
            AccelerationFactor = 1.20
        },
        new MaterialPreset
        {
            Name = "МДФ 2800×2070",
            SheetWidthMm = 2800,
            SheetHeightMm = 2070,
            MarginLeftMm = 20,
            MarginRightMm = 20,
            MarginTopMm = 20,
            MarginBottomMm = 20,
            DefaultBitDiameterMm = 6.0,
            DefaultPartGapMm = 8.0,
            CuttingFeedMmPerMin = 4000,
            RapidFeedMmPerMin = 11000,
            AccelerationFactor = 1.25
        },
        new MaterialPreset
        {
            Name = "Акрил / Оргстекло 2050×3050",
            SheetWidthMm = 2050,
            SheetHeightMm = 3050,
            MarginLeftMm = 12,
            MarginRightMm = 12,
            MarginTopMm = 12,
            MarginBottomMm = 12,
            DefaultBitDiameterMm = 4.0,
            DefaultPartGapMm = 6.0,
            CuttingFeedMmPerMin = 2200,
            RapidFeedMmPerMin = 9000,
            AccelerationFactor = 1.30
        },
        new MaterialPreset
        {
            Name = "ЛДСП (Дуб Сонома) 2800×2070",
            SheetWidthMm = 2800,
            SheetHeightMm = 2070,
            MarginLeftMm = 20,
            MarginRightMm = 20,
            MarginTopMm = 20,
            MarginBottomMm = 20,
            DefaultBitDiameterMm = 6.0,
            DefaultPartGapMm = 10.0,
            CuttingFeedMmPerMin = 4500,
            RapidFeedMmPerMin = 12000,
            AccelerationFactor = 1.25
        }
    };
}
