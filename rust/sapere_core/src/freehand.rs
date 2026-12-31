//! Turns pen input into the outline of a pressure-sensitive stroke.
//!
//! This follows version 2.5.2 of the Dart package `perfect_freehand`
//! (MIT, Steve Ruiz) step by step, including the order of the floating-point
//! operations, so that existing notes keep looking the same.

use std::f64::consts::PI;
use std::ops::{Add, Mul, Neg, Sub};

/// How fast simulated pressure follows the speed of the pen.
const RATE_OF_PRESSURE_CHANGE: f64 = 0.275;

const DEFAULT_PRESSURE: f64 = 0.5;

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Vec2 {
    pub x: f64,
    pub y: f64,
}

impl Vec2 {
    pub const ZERO: Self = Self::new(0.0, 0.0);

    pub const fn new(x: f64, y: f64) -> Self {
        Self { x, y }
    }

    pub fn is_finite(self) -> bool {
        self.x.is_finite() && self.y.is_finite()
    }

    pub fn distance_squared(self, other: Self) -> f64 {
        let delta = self - other;
        delta.dot(delta)
    }

    fn dot(self, other: Self) -> f64 {
        self.x * other.x + self.y * other.y
    }

    fn perpendicular(self) -> Self {
        Self::new(self.y, -self.x)
    }

    fn unit(self) -> Self {
        let length = self.dot(self).sqrt();
        if length == 0.0 {
            Self::ZERO
        } else {
            Self::new(self.x / length, self.y / length)
        }
    }

    fn rotated_around(self, center: Self, radians: f64) -> Self {
        let (sin, cos) = (radians.sin(), radians.cos());
        let p = self - center;
        Self::new(p.x * cos - p.y * sin, p.x * sin + p.y * cos) + center
    }

    fn lerp(self, t: f64, other: Self) -> Self {
        if !self.is_finite() {
            other
        } else if !other.is_finite() {
            self
        } else {
            Self::new(lerp(self.x, other.x, t), lerp(self.y, other.y, t))
        }
    }
}

impl Add for Vec2 {
    type Output = Self;
    fn add(self, other: Self) -> Self {
        Self::new(self.x + other.x, self.y + other.y)
    }
}

impl Sub for Vec2 {
    type Output = Self;
    fn sub(self, other: Self) -> Self {
        Self::new(self.x - other.x, self.y - other.y)
    }
}

impl Mul<f64> for Vec2 {
    type Output = Self;
    fn mul(self, factor: f64) -> Self {
        Self::new(self.x * factor, self.y * factor)
    }
}

impl Neg for Vec2 {
    type Output = Self;
    fn neg(self) -> Self {
        Self::new(-self.x, -self.y)
    }
}

/// Like Dart's `lerpDouble`: equal values are returned without rounding.
fn lerp(a: f64, b: f64, t: f64) -> f64 {
    if a == b { a } else { a * (1.0 - t) + b * t }
}

/// A point as the pen reported it.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct InputPoint {
    pub position: Vec2,
    pub pressure: Option<f64>,
}

impl InputPoint {
    pub const fn new(x: f64, y: f64, pressure: Option<f64>) -> Self {
        Self {
            position: Vec2::new(x, y),
            pressure,
        }
    }
}

/// How a stroke narrows towards one of its ends.
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Taper {
    None,
    /// Over the whole length of the stroke.
    Full,
    Length(f64),
}

impl Taper {
    /// The length of the tapered part, or 0 if there is none.
    fn length(self, size: f64, total_length: f64) -> f64 {
        match self {
            Taper::None => 0.0,
            Taper::Full => size.max(total_length),
            Taper::Length(length) => length,
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct End {
    /// Whether the end is round. Only used without a taper.
    pub cap: bool,
    pub taper: Taper,
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct StrokeOptions {
    /// Diameter of the stroke.
    pub size: f64,
    /// How much pressure changes the diameter.
    pub thinning: f64,
    /// How much the edges are softened.
    pub smoothing: f64,
    /// How much variation is removed from the input.
    pub streamline: f64,
    /// Derive the pressure from the speed instead of using the input's.
    pub simulate_pressure: bool,
    pub start: End,
    pub end: End,
    /// Whether the pen has been lifted.
    pub is_complete: bool,
}

impl Default for StrokeOptions {
    /// The app's defaults, which are left out when a note is saved.
    fn default() -> Self {
        let end = End {
            cap: true,
            taper: Taper::None,
        };
        Self {
            size: 10.0,
            thinning: 0.5,
            smoothing: 0.0,
            streamline: 0.5,
            simulate_pressure: true,
            start: end,
            end,
            is_complete: false,
        }
    }
}

struct StrokePoint {
    position: Vec2,
    pressure: f64,
    /// Direction from this point to the previous one.
    vector: Vec2,
    /// Distance to the previous point.
    distance: f64,
    /// Distance from the start of the stroke.
    running_length: f64,
    /// Which input point this one comes from.
    source: usize,
}

impl StrokePoint {
    fn simulated_pressure(&self, previous: f64, size: f64) -> f64 {
        let speed = (self.distance / size).min(1.0);
        let rate = (1.0 - speed).min(1.0);
        (previous + (rate - previous) * (speed * RATE_OF_PRESSURE_CHANGE)).min(1.0)
    }
}

/// The polygon around the stroke that `points` describe.
///
/// Empty if there is nothing to draw.
pub fn outline(points: &[InputPoint], options: &StrokeOptions) -> Vec<Vec2> {
    outline_with(points, options, |_, _| {})
}

/// Like [`outline`], and stores the simulated pressure in `points`, so that it
/// doesn't have to be simulated again.
///
/// Only makes sense for a complete stroke with simulated pressure.
pub fn outline_remembering_pressure(
    points: &mut [InputPoint],
    options: &StrokeOptions,
) -> Vec<Vec2> {
    let mut simulated = Vec::new();
    let polygon = outline_with(points, options, |index, pressure| {
        simulated.push((index, pressure));
    });
    for (index, pressure) in simulated {
        points[index].pressure = Some(pressure);
    }
    polygon
}

fn outline_with(
    points: &[InputPoint],
    options: &StrokeOptions,
    on_simulated: impl FnMut(usize, f64),
) -> Vec<Vec2> {
    let points = stroke_points(points, options);
    outline_points(&points, options, on_simulated)
}

/// Fills in very short strokes, which would otherwise have no direction.
fn pad_short_input(points: &[InputPoint]) -> Vec<(Vec2, f64)> {
    let mut padded: Vec<_> = points
        .iter()
        .map(|point| (point.position, point.pressure.unwrap_or(DEFAULT_PRESSURE)))
        .collect();

    if padded.len() == 2 && padded[0] == padded[1] {
        padded.pop();
    }
    if let [first, last] = padded[..] {
        padded.truncate(1);
        padded.extend((1..5).map(|step| lerp_point(first, last, f64::from(step) / 4.0)));
    }
    if let [(position, pressure)] = padded[..] {
        padded.push((position + Vec2::new(1.0, 1.0), pressure));
    }
    padded
}

/// Interpolates position and pressure. A point that isn't finite is ignored.
fn lerp_point(a: (Vec2, f64), b: (Vec2, f64), t: f64) -> (Vec2, f64) {
    if !a.0.is_finite() {
        b
    } else if !b.0.is_finite() {
        a
    } else {
        (a.0.lerp(t, b.0), lerp(a.1, b.1, t))
    }
}

/// Smooths the input and measures the distances along the stroke.
fn stroke_points(input: &[InputPoint], options: &StrokeOptions) -> Vec<StrokePoint> {
    let points = pad_short_input(input);
    let Some(&first) = points.first() else {
        return Vec::new();
    };

    let t = 0.15 + (1.0 - options.streamline) * 0.85;
    let last_index = points.len() - 1;

    let mut result = Vec::with_capacity(points.len() + 1);
    result.push(StrokePoint {
        position: first.0,
        pressure: first.1,
        vector: Vec2::ZERO,
        distance: 0.0,
        running_length: 0.0,
        source: 0,
    });

    let mut previous = first;
    let mut running_length = 0.0;
    let mut reached_minimum_length = false;

    for (index, &target) in points.iter().enumerate() {
        let point = if options.is_complete && index == last_index {
            target
        } else {
            lerp_point(previous, target, t)
        };
        if point == previous {
            continue;
        }

        let distance = point.0.distance_squared(previous.0).sqrt();
        running_length += distance;

        // Ignore the noise from putting the pen down
        if index < last_index && !reached_minimum_length {
            if running_length < options.size {
                continue;
            }
            reached_minimum_length = true;
        }

        result.push(StrokePoint {
            position: point.0,
            pressure: point.1,
            vector: (previous.0 - point.0).unit(),
            distance,
            running_length,
            source: index.min(input.len() - 1),
        });
        previous = point;
    }

    if let [first, second, ..] = &mut result[..] {
        first.vector = second.vector;
    }
    result
}

fn radius_at(options: &StrokeOptions, pressure: f64) -> f64 {
    options.size * (0.5 - options.thinning * (0.5 - pressure))
}

fn ease_in_out(t: f64) -> f64 {
    t * (2.0 - t)
}

fn ease_out_cubic(t: f64) -> f64 {
    let t = t - 1.0;
    t * t * t + 1.0
}

/// `start`, `start + step`, ... up to 1. The sum accumulates the same rounding
/// as the Dart loops, which decides whether the last step is included.
fn steps(start: f64, step: f64) -> impl Iterator<Item = f64> {
    std::iter::successors(Some(start), move |t| Some(t + step)).take_while(|t| *t <= 1.0)
}

fn outline_points(
    points: &[StrokePoint],
    options: &StrokeOptions,
    mut on_simulated: impl FnMut(usize, f64),
) -> Vec<Vec2> {
    let (Some(first), Some(last)) = (points.first(), points.last()) else {
        return Vec::new();
    };
    if options.size <= 0.0 {
        return Vec::new();
    }

    const CORNER_STEP: f64 = 1.0 / 13.0;
    const END_CAP_STEP: f64 = 1.0 / 29.0;

    let size = options.size;
    let total_length = last.running_length;
    let taper_start = options.start.taper.length(size, total_length);
    let taper_end = options.end.taper.length(size, total_length);
    let min_distance = (size * options.smoothing) * (size * options.smoothing);

    // The two sides of the stroke
    let mut left = Vec::with_capacity(points.len() * 2 + 48);
    let mut right = Vec::with_capacity(points.len() + 16);

    // Strokes almost always start slowly, so average the first few pressures
    // to prevent every line from having a fat start.
    let mut previous_pressure = first.pressure;
    for point in &points[..(points.len() - 1).min(10)] {
        let pressure = if options.simulate_pressure {
            point.simulated_pressure(previous_pressure, size)
        } else {
            point.pressure
        };
        previous_pressure = (previous_pressure + pressure) / 2.0;
    }

    let mut radius = radius_at(options, last.pressure);
    let mut first_radius = None;
    let mut previous_vector = first.vector;
    let mut previous_left = first.position;
    let mut previous_right = first.position;
    // Prevents the same corner from being detected twice
    let mut after_corner = false;

    for (index, stroke_point) in points.iter().enumerate() {
        let StrokePoint {
            position: point,
            vector,
            running_length,
            ..
        } = *stroke_point;
        let next = points.get(index + 1);

        // Ignore the noise from lifting the pen
        if next.is_some()
            && options.is_complete
            && !after_corner
            && total_length - running_length < size / 2.0
        {
            continue;
        }

        radius = if options.thinning == 0.0 {
            size / 2.0
        } else if options.simulate_pressure {
            previous_pressure = stroke_point.simulated_pressure(previous_pressure, size);
            on_simulated(stroke_point.source, previous_pressure);
            radius_at(options, previous_pressure)
        } else {
            radius_at(options, stroke_point.pressure)
        };
        first_radius.get_or_insert(radius);

        let start_strength = if running_length < taper_start {
            ease_in_out(running_length / taper_start)
        } else {
            1.0
        };
        let end_strength = if total_length - running_length < taper_end {
            ease_out_cubic((total_length - running_length) / taper_end)
        } else {
            1.0
        };
        radius = (radius * start_strength.min(end_strength)).max(0.01);

        let next_vector = next.map_or(vector, |next| next.vector);
        let next_dot = next.map_or(1.0, |next| vector.dot(next.vector));
        let previous_dot = vector.dot(previous_vector);

        // Slightly obtuse angles count as sharp corners too
        let max_corner_dot = size / 128.0;
        let is_corner = previous_dot < max_corner_dot && !after_corner;
        let is_next_corner = next_dot < max_corner_dot;

        if is_corner || is_next_corner {
            let offset = previous_vector.perpendicular() * radius;
            for t in steps(0.0, CORNER_STEP) {
                left.push((point - offset).rotated_around(point, PI * t));
                right.push((point + offset).rotated_around(point, PI * -t));
            }

            // Left and right swap because the direction changes
            let offset = next_vector.perpendicular() * radius;
            let corner_left = (point + offset).rotated_around(point, -PI);
            let corner_right = (point - offset).rotated_around(point, PI);
            left.push(corner_left);
            right.push(corner_right);
            previous_left = corner_right;
            previous_right = corner_left;

            after_corner |= is_next_corner;
            continue;
        }
        after_corner = false;

        if next.is_none() {
            let offset = vector.perpendicular() * radius;
            left.push(point - offset);
            right.push(point + offset);
            continue;
        }

        let offset = next_vector.lerp(next_dot, vector).perpendicular() * radius;
        let candidate = point - offset;
        if index <= 1 || previous_left.distance_squared(candidate) > min_distance {
            left.push(candidate);
            previous_left = candidate;
        }
        let candidate = point + offset;
        if index <= 1 || previous_right.distance_squared(candidate) > min_distance {
            right.push(candidate);
            previous_right = candidate;
        }
        previous_vector = vector;
    }

    let first_point = first.position;
    let is_tapered = taper_start > 0.0 || taper_end > 0.0;

    if points.len() == 1 && (!is_tapered || options.is_complete) {
        // Too short to have sides: draw a dot
        let last_point = first_point + first.vector;
        let direction = (first_point - last_point).perpendicular().unit();
        let start = first_point + direction * -first_radius.unwrap_or(radius);
        return steps(CORNER_STEP, CORNER_STEP)
            .map(|t| start.rotated_around(first_point, PI * 2.0 * t))
            .collect();
    }

    // Go up the left side, around the end, down the right side, and around
    // the start.
    let first_left = left.first().copied();
    let first_right = right.first().copied();
    let mut polygon = left;

    let direction = (-last.vector).perpendicular();
    let last_point = if points.len() > 1 {
        last.position
    } else {
        first_point + first.vector
    };
    if taper_end > 0.0 || (taper_start > 0.0 && points.len() == 1) {
        polygon.push(last_point);
    } else if options.end.cap {
        // One and a half turns, which prevents wrong caps on sharp end turns
        let start = last_point + direction * radius;
        polygon.extend(
            steps(END_CAP_STEP, END_CAP_STEP)
                .map(|t| start.rotated_around(last_point, PI * 3.0 * t)),
        );
    } else {
        polygon.extend([
            last_point + direction * radius,
            last_point + direction * (radius * 0.99),
            last_point - direction * (radius * 0.99),
            last_point - direction * radius,
        ]);
    }

    polygon.extend(right.iter().rev());

    if let (Some(first_left), Some(first_right)) = (first_left, first_right)
        && points.len() > 1
        && taper_start <= 0.0
    {
        if options.start.cap {
            polygon.extend(
                steps(CORNER_STEP, CORNER_STEP)
                    .map(|t| first_right.rotated_around(first_point, PI * t)),
            );
        } else {
            let across = first_left - first_right;
            polygon.extend([
                first_point - across * 0.5,
                first_point - across * 0.51,
                first_point + across * 0.51,
                first_point + across * 0.5,
            ]);
        }
    }

    polygon
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn nothing_to_draw() {
        assert_eq!(outline(&[], &StrokeOptions::default()), []);
        let options = StrokeOptions {
            size: 0.0,
            ..Default::default()
        };
        assert_eq!(outline(&[InputPoint::new(1.0, 2.0, None)], &options), []);
    }

    #[test]
    fn a_line_has_the_width_of_the_pen() {
        let points: Vec<_> = (0..20)
            .map(|x| InputPoint::new(f64::from(x) * 10.0, 50.0, Some(0.5)))
            .collect();
        let options = StrokeOptions {
            simulate_pressure: false,
            is_complete: true,
            ..Default::default()
        };
        let polygon = outline(&points, &options);
        let top = polygon.iter().map(|p| p.y).fold(f64::MAX, f64::min);
        let bottom = polygon.iter().map(|p| p.y).fold(f64::MIN, f64::max);
        assert!((bottom - top - options.size).abs() < 0.1, "{top} {bottom}");
    }

    #[test]
    fn invalid_points_dont_panic() {
        let nan = InputPoint::new(f64::NAN, f64::INFINITY, Some(f64::NAN));
        let ok = InputPoint::new(3.0, 4.0, None);
        for points in [vec![nan], vec![nan, ok], vec![ok, nan, ok], vec![nan; 40]] {
            outline(&points, &StrokeOptions::default());
        }
    }
}
