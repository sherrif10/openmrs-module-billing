/*
 * The contents of this file are subject to the OpenMRS Public License
 * Version 1.1 (the "License"); you may not use this file except in
 * compliance with the License. You may obtain a copy of the License at
 * http://license.openmrs.org
 *
 * Software distributed under the License is distributed on an "AS IS"
 * basis, WITHOUT WARRANTY OF ANY KIND, either express or implied. See the
 * License for the specific language governing rights and limitations
 * under the License.
 *
 * Copyright (C) OpenMRS, LLC.  All Rights Reserved.
 */
package org.openmrs.module.billing;

import lombok.extern.slf4j.Slf4j;
import org.openmrs.api.context.Context;
import org.openmrs.module.BaseModuleActivator;
import org.openmrs.module.Module;
import org.openmrs.module.ModuleFactory;
import org.openmrs.module.billing.pay1.Pay1SyncTask;
import org.openmrs.module.billing.pay1.Pay1Visits;
import org.openmrs.module.billing.web.CashierWebConstants;
import org.openmrs.module.web.WebModuleUtil;
import org.openmrs.scheduler.SchedulerService;
import org.openmrs.scheduler.TaskDefinition;

import java.util.Date;

/**
 * This class contains the logic that is run every time this module is either started or stopped.
 */
@Slf4j
public class BillingModuleActivator extends BaseModuleActivator {
	
	/**
	 * @see BaseModuleActivator#contextRefreshed()
	 */
	@Override
	public void contextRefreshed() {
		log.info("OpenMRS Billing Module refreshed");
	}
	
	/**
	 * @see BaseModuleActivator#started()
	 */
	@Override
	public void started() {
		registerPay1SyncTask();
		try {
			Pay1Visits.ensurePaymentMode();
		}
		catch (Exception e) {
			log.error("Could not create the Pay1 payment mode", e);
		}
		log.info("OpenMRS Billing Module started");
	}
	
	/**
	 * MediHealth: the every-minute task that hands new bills to Pay1 (it does nothing until automatic
	 * sending is switched on on the Pay1 page). Created once; an administrator may stop it in the
	 * scheduler.
	 */
	private void registerPay1SyncTask() {
		try {
			SchedulerService scheduler = Context.getSchedulerService();
			if (scheduler.getTaskByName(Pay1SyncTask.TASK_NAME) != null) {
				return;
			}
			TaskDefinition task = new TaskDefinition();
			task.setName(Pay1SyncTask.TASK_NAME);
			task.setDescription("Sends new PENDING bills to Pay1One when automatic sending is on (billing module)");
			task.setTaskClass(Pay1SyncTask.class.getName());
			task.setStartTime(new Date());
			task.setRepeatInterval(60L);
			task.setStartOnStartup(true);
			scheduler.saveTaskDefinition(task);
			scheduler.scheduleTask(task);
		}
		catch (Exception e) {
			log.error("Could not create the Pay1 sync task", e);
		}
	}
	
	/**
	 * @see BaseModuleActivator#stopped()
	 */
	@Override
	public void stopped() {
		Module module = ModuleFactory.getModuleById(CashierWebConstants.OPENHMIS_CASHIER_MODULE_ID);
		WebModuleUtil.unloadFilters(module);
		
		log.info("OpenMRS Billing Module stopped");
	}
}
