CREATE INDEX ix_app_owner_time ON material_applications(applicant_id, create_time, id);
CREATE INDEX ix_app_owner_status_time ON material_applications(applicant_id, status, create_time, id);
CREATE INDEX ix_app_time ON material_applications(create_time, id);
CREATE INDEX ix_in_owner_time ON stock_ins(operator_id, inbound_time, id);
CREATE INDEX ix_out_owner_time ON stock_outs(operator_id, outbound_time, id);
CREATE INDEX ix_in_time ON stock_ins(inbound_time, id);
CREATE INDEX ix_out_time ON stock_outs(outbound_time, id);
CREATE INDEX ix_material_quantity ON materials(quantity, id);
