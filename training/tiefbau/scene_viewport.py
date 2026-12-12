"""Coordinate transforms for local inspection of full-resolution scene images."""

from PIL import Image


class SceneViewport:
    def __init__(self, image, canvas_size):
        self.image = image
        self.canvas_size = canvas_size
        width, height = image.size
        canvas_width, canvas_height = canvas_size
        self.fit_scale = min(canvas_width / width, canvas_height / height, 1.0)
        self.reset()

    def reset(self):
        self.scale = self.fit_scale
        self.left = self.top = 0.0

    @property
    def source_size(self):
        return tuple(min(size, view / self.scale) for size, view in zip(self.image.size, self.canvas_size))

    @property
    def display_size(self):
        return tuple(max(1, round(size * self.scale)) for size in self.source_size)

    @property
    def ratios(self):
        return tuple(display / source for display, source in zip(self.display_size, self.source_size))

    def to_image(self, x, y):
        sx, sy = self.ratios
        return self.left + x / sx, self.top + y / sy

    def to_canvas(self, x, y):
        sx, sy = self.ratios
        return (x - self.left) * sx, (y - self.top) * sy

    def move(self, left, top):
        width, height = self.source_size
        self.left = min(max(left, 0), self.image.width - width)
        self.top = min(max(top, 0), self.image.height - height)

    def zoom(self, x, y, factor):
        x = min(max(x, 0), self.display_size[0])
        y = min(max(y, 0), self.display_size[1])
        anchor_x, anchor_y = self.to_image(x, y)
        self.scale = min(max(self.fit_scale, self.scale * factor), 4.0)
        sx, sy = self.ratios
        self.move(anchor_x - x / sx, anchor_y - y / sy)

    def pan(self, dx, dy):
        left, top = self.to_image(-dx, -dy)
        self.move(left, top)

    def render(self):
        width, height = self.source_size
        box = self.left, self.top, self.left + width, self.top + height
        return self.image.transform(self.display_size, Image.Transform.EXTENT, box, Image.Resampling.BILINEAR)
