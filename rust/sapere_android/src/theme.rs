//! The colors of the app when the person chooses one.

use material_colors::color::Rgb;
use material_colors::hct::Hct;
use material_colors::scheme::Scheme;
use material_colors::scheme::variant::SchemeTonalSpot;

/// The colors of Material 3 for `seed`, as ARGB, in the order that
/// `Theme.kt` reads.
pub fn colors(seed: u32, is_dark: bool) -> Vec<u32> {
    let [_, red, green, blue] = seed.to_be_bytes();
    let seed = Hct::new(Rgb::new(red, green, blue));
    let scheme = Scheme::from(SchemeTonalSpot::new(seed, is_dark, Some(0.0)).scheme);
    [
        scheme.primary,
        scheme.on_primary,
        scheme.primary_container,
        scheme.on_primary_container,
        scheme.inverse_primary,
        scheme.secondary,
        scheme.on_secondary,
        scheme.secondary_container,
        scheme.on_secondary_container,
        scheme.tertiary,
        scheme.on_tertiary,
        scheme.tertiary_container,
        scheme.on_tertiary_container,
        scheme.background,
        scheme.on_background,
        scheme.surface,
        scheme.on_surface,
        scheme.surface_variant,
        scheme.on_surface_variant,
        scheme.surface_tint,
        scheme.inverse_surface,
        scheme.inverse_on_surface,
        scheme.error,
        scheme.on_error,
        scheme.error_container,
        scheme.on_error_container,
        scheme.outline,
        scheme.outline_variant,
        scheme.scrim,
        scheme.surface_bright,
        scheme.surface_dim,
        scheme.surface_container,
        scheme.surface_container_high,
        scheme.surface_container_highest,
        scheme.surface_container_low,
        scheme.surface_container_lowest,
    ]
    .map(|color| u32::from_be_bytes([0xFF, color.red, color.green, color.blue]))
    .to_vec()
}
