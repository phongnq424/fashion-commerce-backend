-- A colour's photos are shared by every size of that colour.
-- Keep legacy SKU photos intact. A cover photo can also belong to a colour.
ALTER TABLE product_images ADD COLUMN color_value_id UUID;
ALTER TABLE product_option_values
    ADD CONSTRAINT uq_product_option_values_id_product UNIQUE (id, product_id);
ALTER TABLE product_images
    ADD CONSTRAINT fk_product_images_color_product
        FOREIGN KEY (color_value_id, product_id)
        REFERENCES product_option_values (id, product_id) ON DELETE RESTRICT,
    ADD CONSTRAINT ck_product_images_one_scope
        CHECK (color_value_id IS NULL OR variant_id IS NULL);
CREATE INDEX ix_product_images_color ON product_images (product_id, color_value_id, sort_order);
