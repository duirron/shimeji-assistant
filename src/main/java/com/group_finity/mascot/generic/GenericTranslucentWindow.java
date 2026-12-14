package com.group_finity.mascot.generic;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.util.logging.Logger;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JWindow;

import com.group_finity.mascot.image.NativeImage;
import com.group_finity.mascot.image.TranslucentWindow;

/**
 * Transparent window for non-Windows platforms, using the per-pixel
 * translucency built into Java (no native code needed).
 *
 * Original Author: Yuki Yamada of Group Finity (http://www.group-finity.com/Shimeji/)
 * Currently developed by Shimeji-ee Group.
 */
class GenericTranslucentWindow extends JWindow implements TranslucentWindow {

	private static final long serialVersionUID = 1L;

	private static final Logger log = Logger.getLogger(GenericTranslucentWindow.class.getName());

	private static boolean warned = false;

	/**
	 * To view images.
	 */
	private GenericNativeImage image;

	private final JPanel panel;
	private float alpha = 1.0f;

	public GenericTranslucentWindow() {
		final GraphicsDevice device = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
		if (device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT)) {
			setBackground(new Color(0, 0, 0, 0));
		} else if (!warned) {
			warned = true;
			log.warning("Per-pixel window translucency is not supported here (is a compositing window manager running?)");
		}

		this.panel = new JPanel() {
			private static final long serialVersionUID = 1L;

			@Override
			protected void paintComponent(final Graphics g) {
				if (getImage() != null) {
					g.drawImage(getImage().getManagedImage(), 0, 0, null);
				}
			}
		};
		this.panel.setOpaque(false);
		this.setContentPane(this.panel);
	}

	@Override
	protected void addImpl(final Component comp, final Object constraints, final int index) {
		super.addImpl(comp, constraints, index);
		if (comp instanceof JComponent jcomp) {
			jcomp.setOpaque(false);
		}
	}

	public void setAlpha(final float alpha) {
		this.alpha = alpha;
		final GraphicsDevice device = getGraphicsConfiguration().getDevice();
		if (device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.TRANSLUCENT)) {
			setOpacity(alpha);
		}
	}

	public float getAlpha() {
		return this.alpha;
	}

	@Override
	public Component asComponent() {
		return this;
	}

	@Override
	public String toString() {
		return "LayeredWindow[hashCode="+hashCode()+",bounds="+getBounds()+"]";
	}

	public GenericNativeImage getImage() {
		return this.image;
	}

	public void setImage(final NativeImage image) {
		this.image = (GenericNativeImage)image;
	}

	public void updateImage() {
		validate();
		this.repaint();
	}

	@Override
	public void bringToFront() {
		super.toFront();
	}
}
