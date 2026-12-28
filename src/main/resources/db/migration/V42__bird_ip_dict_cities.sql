-- Batch-fill missing city remarks for bird_ip_code dictionary entries.
UPDATE sys_dict_data SET remark = CASE dict_value
  WHEN 'MRn-tfn' THEN '杭州'
  WHEN 'MRn-yhn-xc' THEN '武汉'
  WHEN 'MRn-yhn' THEN '武汉'
  WHEN 'MR-bzn' THEN '合肥'
  WHEN 'MR-ryxn' THEN '杭州'
  WHEN 'MR-mdn' THEN '洛阳'
  WHEN 'MR-jzn' THEN '台州'
  WHEN 'MR-JX-zyn' THEN '九江'
  WHEN 'MR-dsg-xdn' THEN '杭州'
  WHEN 'MR-SN-mq-cx' THEN '杭州'
  WHEN 'MR-SN-hxq-cx' THEN '杭州'
  WHEN 'MR-SN-yw-cx' THEN '杭州'
  ELSE remark
END
WHERE dict_type = 'bird_ip_code'
  AND (remark IS NULL OR TRIM(remark) = '');
